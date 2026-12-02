// Jedyne miejsce zarządzania rozmową z agentem ElevenLabs (oficjalny @elevenlabs/react).
// Musi działać wewnątrz <ConversationProvider> (komponent VoiceAssistant).
//
// Kolejność startu (docs/ELEVENLABS_AGENT.md §6):
//   1. klik → zgoda na mikrofon (getUserMedia),
//   2. jednorazowy signed URL z naszego backendu,
//   3. conversation.startSession({ signedUrl }) – WebSocket obsługuje SDK.

import { useCallback, useEffect, useRef, useState } from 'react'
import { useConversation } from '@elevenlabs/react'
import type { DisconnectionDetails, MessagePayload } from '@elevenlabs/react'

import { fetchEventById } from '../../../services/eventsService'
import { VoiceServiceError, fetchSignedUrl } from '../services/voiceService'
import type {
    AgentMode,
    TranscriptEntry,
    VoiceError,
    VoicePhase,
    VoicePlan,
    VoiceRecommendation,
    VoiceSuggestedEvent,
} from '../types/voice'
import type { Event } from '../../discover/types/event'
import { pluralizeEvents } from '../../discover/utils/eventUtils'

// Najwięcej kart w jednej rekomendacji (każde id to osobne zapytanie GET /api/events/{id})
const MAX_RECOMMENDED = 12
import { parsePlanPayload } from '../utils/planPayload'
import { notifyAgentDataChanged } from '../agentSync'
import { currentPlanDate } from '../voiceEvents'
import { getApiToken } from '../../../services/apiClient'
import { addToGuestPlan, describeEntry, getGuestPlan, removeFromGuestPlan, toGuestEntry } from '../../dayplans/guestPlan'
import { getLanguage, t, useLanguage } from '../../../i18n'
import type { AppLanguage } from '../../../i18n'

// Funkcja, nie stała – komunikat w języku wybranym w chwili błędu
// ---------- Język rozmowy ----------
// Agent mówi w języku interfejsu. Przekazujemy go:
//  1. zawsze – jako zmienną dynamiczną ui_language (prompt agenta: docs/ELEVENLABS_AGENT.md §12),
//     z której agent bierze też replyLang dla narzędzi (nasze teksty z backendu po angielsku),
//  2. opcjonalnie – jako override języka i pierwszej wiadomości (VITE_ELEVENLABS_LANGUAGE_OVERRIDE=true).
//     Override działa tylko, gdy agent ma go włączonego w ustawieniach (Security → Overrides); inaczej
//     ElevenLabs odrzuca połączenie, dlatego domyślnie jest wyłączony.
//  3. zmiana języka w trakcie rozmowy – sendContextualUpdate (agent nie odpowiada na nią od razu,
//     ale od następnej wypowiedzi używa nowego języka).
const LANGUAGE_OVERRIDE = import.meta.env.VITE_ELEVENLABS_LANGUAGE_OVERRIDE === 'true'

const LANGUAGE_NAMES: Record<AppLanguage, string> = { pl: 'Polish', en: 'English' }

function languageSwitchNote(language: AppLanguage): string {
    return (
        `The user switched the app interface language to ${LANGUAGE_NAMES[language]} (ui_language=${language}). ` +
        `From now on speak ${LANGUAGE_NAMES[language]} and pass replyLang="${language}" to tools. ` +
        'Keep names of events, venues, streets and districts in their original form.'
    )
}

const connectionError = (): VoiceError => ({ kind: 'connection', message: t('voice.errors.connection') })

// Zgoda na mikrofon PRZED pobraniem signed URL (adres jest jednorazowy i krótko ważny).
// Strumień od razu zamykamy – SDK otwiera własny, a zgoda przeglądarki zostaje.
async function requestMicrophone(): Promise<VoiceError | null> {
    if (!navigator.mediaDevices?.getUserMedia) {
        return {
            kind: 'mic-unavailable',
            message: t('voice.errors.micUnsupported'),
        }
    }
    try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
        stream.getTracks().forEach((track) => track.stop())
        return null
    } catch (error) {
        const name = error instanceof DOMException ? error.name : ''
        if (name === 'NotAllowedError' || name === 'SecurityError') {
            return {
                kind: 'mic-denied',
                message: t('voice.errors.micDenied'),
            }
        }
        if (name === 'NotFoundError' || name === 'OverconstrainedError') {
            return { kind: 'mic-unavailable', message: t('voice.errors.micNotFound') }
        }
        return {
            kind: 'mic-unavailable',
            message: t('voice.errors.micBusy'),
        }
    }
}

// Parametr narzędzia: tablica id albo tekst z id po przecinku (kontrakt §6)
function parseEventIds(value: unknown): string[] {
    const list = Array.isArray(value) ? value : typeof value === 'string' ? value.split(',') : []
    const ids = list.map((id) => String(id).trim()).filter(Boolean)
    return [...new Set(ids)]
}

// Narzędzia planu gościa (poza hookiem – nie zależą od stanu rozmowy)
function guestPlanSummary(): string {
    const list = getGuestPlan()
    return list.length === 0
        ? 'Plan dnia jest pusty.'
        : `W planie: ${list.map((entry) => `${describeEntry(entry)} [id ${entry.eventId}]`).join('; ')}.`
}

function guestEventId(parameters: Record<string, unknown>): string {
    return String(parameters.event_id ?? parameters.eventId ?? '').trim()
}

const LOGGED_IN = 'Użytkownik jest zalogowany – użyj add_event_to_my_day / remove_event_from_my_day.'

export function useVoiceAgent() {
    // Etap przed połączeniem (mikrofon, signed URL, oczekiwanie na SDK); null = decyduje status SDK
    const [preparing, setPreparing] = useState<'requesting-mic' | 'preparing' | null>(null)
    const [error, setError] = useState<VoiceError | null>(null)
    const [notice, setNotice] = useState<string | null>(null)
    const [transcript, setTranscript] = useState<TranscriptEntry[]>([])
    const [suggested, setSuggested] = useState<VoiceSuggestedEvent[]>([])
    const [plan, setPlan] = useState<VoicePlan | null>(null)
    // Numer rozmowy: odpowiedzi narzędzia z poprzedniej sesji nie trafiają do nowej
    const sessionRef = useRef(0)

    // Client tool skonfigurowany w agencie (docs §6). Wydarzenia pobieramy z GET /api/events/{id};
    // nieznane id (404) pomijamy bez błędu. Agent nie czeka na odpowiedź (expects_response: false).
    const showEventsOnMap = useCallback(async (parameters: Record<string, unknown>) => {
        const session = sessionRef.current
        const ids = parseEventIds(parameters.eventIds)
        const results = await Promise.all(ids.map((id) => fetchEventById(id).catch(() => null)))
        const events = results.filter((event) => event !== null)
        if (session === sessionRef.current) {
            setSuggested(
                events.map((event) => ({
                    event,
                    hasLocation: event.venue.lat !== null && event.venue.lng !== null,
                }))
            )
        }
        const located = events.filter((event) => event.venue.lat !== null && event.venue.lng !== null).length
        return `Pokazano ${events.length} wydarzeń w aplikacji (z lokalizacją: ${located}).`
    }, [])

    // Client tool po make_plan (docs §6): mapPayload jako tekst JSON albo obiekt; błędne dane ignorujemy.
    // Wydarzenia wariantu na deszcz pobieramy z GET /api/events/{id} (nieznane id pomijamy).
    const showPlanOnMap = useCallback(async (parameters: Record<string, unknown>) => {
        const session = sessionRef.current
        const payload = parsePlanPayload(parameters.mapPayload)
        if (!payload) return 'Nie udało się odczytać planu.'
        const rain = await Promise.all(
            payload.rainVariantEventIds.map((id) => fetchEventById(id).catch(() => null))
        )
        if (session === sessionRef.current) {
            setPlan({
                start: payload.start,
                stops: payload.stops,
                legs: payload.legs,
                rainVariant: rain.filter((event) => event !== null),
            })
        }
        return `Pokazano plan w aplikacji: ${payload.stops.length} punktów.`
    }, [])

    // ---------- Rekomendacje: client tool display_recommended_events ----------
    // Agent przekazuje { event_ids: string[] } (dopuszczamy też tekst „id1,id2”). Dane wydarzeń pobieramy
    // z GET /api/events/{id} (API nie ma pobierania wielu id naraz) – równolegle, w kolejności od agenta.
    // Każde wywołanie to osobny blok kart w historii, przypięty do miejsca w rozmowie (afterIndex).
    const [recommendations, setRecommendations] = useState<VoiceRecommendation[]>([])
    const transcriptLengthRef = useRef(0)
    const recommendationCounterRef = useRef(0)
    const recommendationsRef = useRef<VoiceRecommendation[]>([])
    useEffect(() => {
        transcriptLengthRef.current = transcript.length
    }, [transcript])
    useEffect(() => {
        recommendationsRef.current = recommendations
    }, [recommendations])

    // Po nowej rozmowie blok już nie istnieje (resetConversation), więc aktualizacja niczego nie zmieni
    const loadRecommendation = useCallback(async (recommendationId: string, ids: string[]) => {
        const results = await Promise.allSettled(ids.map((id) => fetchEventById(id)))

        const events: Event[] = []
        const missingIds: string[] = []
        let failed = 0
        results.forEach((result, index) => {
            if (result.status === 'rejected') failed++
            else if (result.value === null) missingIds.push(ids[index])
            else events.push(result.value)
        })
        const status: VoiceRecommendation['status'] =
            events.length > 0 ? 'ready' : failed > 0 ? 'error' : 'empty'
        setRecommendations((current) =>
            current.map((item) => (item.id === recommendationId ? { ...item, status, events, missingIds } : item))
        )
        return { events, missingIds, failed }
    }, [])

    const displayRecommendedEvents = useCallback(
        async (parameters: Record<string, unknown>) => {
            const ids = parseEventIds(parameters.event_ids).slice(0, MAX_RECOMMENDED)
            const afterIndex = transcriptLengthRef.current

            if (ids.length === 0) {
                setRecommendations((current) => [
                    ...current,
                    { id: `rec-${++recommendationCounterRef.current}`, afterIndex, eventIds: [], status: 'invalid', events: [], missingIds: [] },
                ])
                return 'Nie wyświetlono wydarzeń: parametr event_ids musi być niepustą listą identyfikatorów.'
            }

            // Ta sama lista co w poprzedniej rekomendacji – nie dublujemy kart
            const last = recommendationsRef.current[recommendationsRef.current.length - 1]
            if (last && last.status !== 'error' && last.eventIds.join('|') === ids.join('|')) {
                return 'Te wydarzenia są już wyświetlone w aplikacji.'
            }

            const recommendationId = `rec-${++recommendationCounterRef.current}`
            const entry: VoiceRecommendation = {
                id: recommendationId,
                afterIndex,
                eventIds: ids,
                status: 'loading',
                events: [],
                missingIds: [],
            }
            recommendationsRef.current = [...recommendationsRef.current, entry]
            setRecommendations((current) => [...current, entry])

            const result = await loadRecommendation(recommendationId, ids)
            if (result.events.length === 0) {
                return result.failed > 0
                    ? 'Nie udało się pobrać wydarzeń z serwera.'
                    : 'Nie znaleziono wydarzeń o podanych identyfikatorach.'
            }
            return (
                `Wyświetlono w aplikacji: ${result.events.length} ${pluralizeEvents(result.events.length)}.` +
                (result.missingIds.length > 0 ? ` Nie znaleziono: ${result.missingIds.join(', ')}.` : '')
            )
        },
        [loadRecommendation]
    )

    // ---------- Plan dnia gościa: client tools add/remove_event_*_guest_plan, get_guest_plan ----------
    // Tylko dla niezalogowanych – plan w localStorage, panel po lewej odświeża się od razu.
    // Zalogowany ma plan na koncie (add_event_to_my_day) – tu odmawiamy, żeby nie rozjechać dwóch planów.
    const addEventToGuestPlan = useCallback(async (parameters: Record<string, unknown>) => {
        if (getApiToken()) return LOGGED_IN
        const id = guestEventId(parameters)
        if (!id) return 'Brak event_id. Ustal z rozmówcą jedno konkretne wydarzenie z wyników search_events.'
        const event = await fetchEventById(id).catch(() => null)
        if (!event) return `Nie znaleziono wydarzenia o id ${id}. Nic nie dodano.`
        const added = addToGuestPlan(event)
        const what = describeEntry(toGuestEntry(event))
        return added ? `Dodano ${what} do planu dnia w panelu po lewej.` : `${what} już jest w planie dnia.`
    }, [])

    const removeEventFromGuestPlan = useCallback(async (parameters: Record<string, unknown>) => {
        if (getApiToken()) return LOGGED_IN
        const id = guestEventId(parameters)
        const removed = id ? removeFromGuestPlan(id) : null
        if (!removed) return `Tego wydarzenia nie ma w planie, nic nie usunięto. ${guestPlanSummary()} Dopytaj, które usunąć.`
        return `Usunięto ${describeEntry(removed)} z planu dnia. ${guestPlanSummary()}`
    }, [])

    const getGuestPlanTool = useCallback(async () => {
        if (getApiToken()) return LOGGED_IN
        return guestPlanSummary()
    }, [])

    // Tylko w trybie deweloperskim (npm run dev): ręczne wywołanie narzędzia z konsoli przeglądarki,
    // np. window.__agentClientTools.display_recommended_events({ event_ids: ['id-1'] })
    useEffect(() => {
        if (!import.meta.env.DEV) return
        const target = window as unknown as { __agentClientTools?: Record<string, unknown> }
        target.__agentClientTools = { display_recommended_events: displayRecommendedEvents }
        return () => {
            delete target.__agentClientTools
        }
    }, [displayRecommendedEvents])

    // Ponowna próba po błędzie pobierania (przycisk przy bloku kart)
    const retryRecommendation = useCallback(
        (recommendationId: string) => {
            const item = recommendations.find((entry) => entry.id === recommendationId)
            if (!item || item.eventIds.length === 0) return
            setRecommendations((current) =>
                current.map((entry) => (entry.id === recommendationId ? { ...entry, status: 'loading' } : entry))
            )
            void loadRecommendation(recommendationId, item.eventIds)
        },
        [recommendations, loadRecommendation]
    )

    // Nowa rozmowa: czyścimy historię, karty i wyniki narzędzi poprzedniej sesji
    const resetConversation = useCallback(() => {
        setTranscript([])
        recommendationsRef.current = []
        setRecommendations([])
        setSuggested([])
        setPlan(null)
        sentTextsRef.current = []
    }, [])

    // Rodzaj bieżącej sesji: 'voice' (mikrofon + głos) albo 'text' (czat bez dźwięku). null = brak sesji.
    const [mode, setMode] = useState<AgentMode | null>(null)
    // Wiadomość wpisana przed połączeniem – wysyłamy ją, gdy sesja tekstowa się połączy
    const pendingTextRef = useRef<string | null>(null)
    // Wysłane przez nas wiadomości – jeśli SDK odeśle je jako wypowiedź użytkownika, nie dublujemy
    const sentTextsRef = useRef<string[]>([])
    const sendUserMessageRef = useRef<(text: string) => void>(() => {})

    const conversation = useConversation({
        // Każde narzędzie typu Client skonfigurowane w agencie musi być tu zarejestrowane
        clientTools: {
            showEventsOnMap,
            showPlanOnMap,
            display_recommended_events: displayRecommendedEvents,
            add_event_to_guest_plan: addEventToGuestPlan,
            remove_event_from_guest_plan: removeEventFromGuestPlan,
            get_guest_plan: getGuestPlanTool,
        },
        onConnect: () => {
            setPreparing(null)
            const pending = pendingTextRef.current
            pendingTextRef.current = null
            if (pending) sendUserMessageRef.current(pending)
        },
        onMessage: ({ message, role, event_id }: MessagePayload) => {
            if (!message.trim()) return
            if (role === 'user') {
                const index = sentTextsRef.current.indexOf(message.trim())
                if (index !== -1) {
                    sentTextsRef.current.splice(index, 1)
                    return
                }
            }
            setTranscript((current) => [
                ...current,
                { id: `${current.length}-${role}-${event_id}`, role, text: message, eventId: event_id },
            ])
        },
        // Użytkownik przerwał agentowi – SDK podaje skróconą treść tego, co faktycznie padło
        onAgentResponseCorrection: ({ corrected_agent_response, event_id }) => {
            setTranscript((current) =>
                current.map((entry) =>
                    entry.role === 'agent' && entry.eventId === event_id
                        ? { ...entry, text: corrected_agent_response }
                        : entry
                )
            )
        },
        // Treść błędu z SDK nie trafia do UI ani do konsoli (może zawierać adres połączenia)
        onError: () => {
            setPreparing(null)
            setError(connectionError())
        },
        onDisconnect: (details: DisconnectionDetails) => {
            notifyAgentDataChanged() // agent mógł zapisać plan lub „Wybieram się”
            setPreparing(null)
            setMode(null)
            pendingTextRef.current = null
            if (details.reason === 'error') {
                setError({
                    kind: 'interrupted',
                    message: t('voice.errors.interrupted'),
                })
            } else if (details.reason === 'agent') {
                setNotice(t('voice.agentEnded'))
            }
        },
    })

    const { status, isSpeaking, isMuted, setMuted, startSession, endSession, sendUserMessage } = conversation
    const isActive = status === 'connected'

    // Język interfejsu zmieniony w trakcie rozmowy → informujemy agenta (bez restartu sesji i bez utraty historii)
    const language = useLanguage()
    const sessionLanguageRef = useRef<AppLanguage | null>(null)
    const { sendContextualUpdate } = conversation
    useEffect(() => {
        if (!isActive) {
            sessionLanguageRef.current = null
            return
        }
        if (sessionLanguageRef.current === null) {
            sessionLanguageRef.current = language
            return
        }
        if (sessionLanguageRef.current !== language) {
            sessionLanguageRef.current = language
            sendContextualUpdate(languageSwitchNote(language))
        }
    }, [isActive, language, sendContextualUpdate])
    // W trakcie rozmowy co kilka sekund odświeżamy „Mój dzień” i plan (zmiany robione przez agenta)
    useEffect(() => {
        if (!isActive) return
        const timer = window.setInterval(notifyAgentDataChanged, 5000)
        return () => window.clearInterval(timer)
    }, [isActive])
    useEffect(() => {
        sendUserMessageRef.current = sendUserMessage
    })

    let phase: VoicePhase
    if (status === 'connected') phase = isSpeaking ? 'speaking' : 'listening'
    else if (status === 'connecting') phase = 'connecting'
    else if (preparing) phase = preparing
    else phase = 'idle'

    // Start sesji: 'voice' = rozmowa głosowa (zgoda na mikrofon), 'text' = czat tekstowy (bez mikrofonu).
    // Ten sam agent, ten sam signed URL z backendu – różni się tylko tryb połączenia SDK (textOnly).
    // Przełączenie trybu w trakcie rozmowy (czat ↔ głos) zachowuje historię; start po zakończonej
    // rozmowie to nowa rozmowa – czyścimy historię i rekomendacje (agent i tak nie pamięta poprzedniej sesji).
    // fresh = false: historię wyczyścił już wywołujący (sendText).
    const start = useCallback(async (kind: AgentMode = 'voice', fresh = true) => {
        if (preparing || status === 'connecting') return
        // Trwa sesja innego rodzaju (np. czat → głos): kończymy ją i zaczynamy nową
        if (status === 'connected') {
            if (mode === kind) return
            await endSession()
        } else if (fresh) {
            resetConversation()
        }
        const session = ++sessionRef.current
        // Użytkownik kliknął „Zakończ” w trakcie przygotowań → nie startujemy sesji
        const cancelled = () => session !== sessionRef.current
        setError(null)
        setNotice(null)

        if (kind === 'voice') {
            setPreparing('requesting-mic')
            const micError = await requestMicrophone()
            if (cancelled()) return
            if (micError) {
                setPreparing(null)
                setError(micError)
                return
            }
        }

        setPreparing('preparing')
        let signed: Awaited<ReturnType<typeof fetchSignedUrl>>
        try {
            signed = await fetchSignedUrl()
        } catch (caught) {
            if (cancelled()) return
            setPreparing(null)
            setError(caught instanceof VoiceServiceError ? caught.voiceError : connectionError())
            return
        }

        if (cancelled()) return

        // Dalsze etapy (connecting → connected) raportuje SDK; błąd startu przychodzi przez onError
        setMode(kind)
        const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Warsaw' }).format(new Date())
        const planDate = currentPlanDate()
        const uiLanguage = getLanguage()
        startSession({
            signedUrl: signed.signedUrl,
            textOnly: kind === 'text',
            // secret__* trafia tylko do nagłówków narzędzi (webhook), model go nie widzi
            dynamicVariables: {
                secret__user_token: signed.userToken,
                today,
                plan_date: planDate ?? today,
                conversation_mode: planDate ? 'plan_day' : 'general',
                user_status: signed.userToken ? 'logged_in' : 'guest',
                ui_language: uiLanguage,
                ui_language_name: LANGUAGE_NAMES[uiLanguage],
            },
            ...(LANGUAGE_OVERRIDE
                ? { overrides: { agent: { language: uiLanguage, firstMessage: t('voice.firstMessage') } } }
                : {}),
        })
    }, [preparing, status, mode, startSession, endSession, resetConversation])

    // Wiadomość tekstowa: w trwającej sesji (głosowej lub tekstowej) wysyłamy od razu,
    // bez sesji – zapamiętujemy ją i uruchamiamy czat tekstowy (wyśle się po połączeniu).
    const sendText = useCallback(
        (raw: string) => {
            const text = raw.trim()
            if (!text) return
            const startsNewConversation = status !== 'connected' && !preparing && status !== 'connecting'
            if (startsNewConversation) resetConversation()
            sentTextsRef.current.push(text)
            setTranscript((current) => [
                ...current,
                { id: `${current.length}-user-local`, role: 'user', text, eventId: -1 },
            ])
            if (status === 'connected') {
                sendUserMessage(text)
                return
            }
            pendingTextRef.current = text
            if (startsNewConversation) void start('text', false)
        },
        [status, preparing, sendUserMessage, start, resetConversation]
    )

    const stop = useCallback(() => {
        sessionRef.current += 1
        pendingTextRef.current = null
        setPreparing(null)
        setMode(null)
        void endSession()
    }, [endSession])

    const toggleMute = useCallback(() => {
        if (isActive) setMuted(!isMuted)
    }, [isActive, isMuted, setMuted])

    return {
        phase,
        isActive,
        isBusy: phase !== 'idle',
        isMuted,
        error,
        notice,
        transcript,
        suggested,
        plan,
        mode,
        recommendations,
        retryRecommendation,
        start,
        sendText,
        stop,
        toggleMute,
        // Poziomy głośności (0–1) do animacji – odczyt bez ponownego renderu
        getInputVolume: conversation.getInputVolume,
        getOutputVolume: conversation.getOutputVolume,
    }
}

export type VoiceAgent = ReturnType<typeof useVoiceAgent>
