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
import type { AgentMode, TranscriptEntry, VoiceError, VoicePhase, VoicePlan, VoiceSuggestedEvent } from '../types/voice'
import { parsePlanPayload } from '../utils/planPayload'

const CONNECTION_ERROR: VoiceError = {
    kind: 'connection',
    message: 'Nie udało się połączyć z asystentem głosowym. Spróbuj ponownie za chwilę.',
}

// Zgoda na mikrofon PRZED pobraniem signed URL (adres jest jednorazowy i krótko ważny).
// Strumień od razu zamykamy – SDK otwiera własny, a zgoda przeglądarki zostaje.
async function requestMicrophone(): Promise<VoiceError | null> {
    if (!navigator.mediaDevices?.getUserMedia) {
        return {
            kind: 'mic-unavailable',
            message: 'Ta przeglądarka nie udostępnia mikrofonu. Otwórz aplikację w aktualnej przeglądarce (https).',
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
                message:
                    'Brak zgody na mikrofon. Zezwól na dostęp w ustawieniach strony (ikona kłódki obok adresu) i spróbuj ponownie.',
            }
        }
        if (name === 'NotFoundError' || name === 'OverconstrainedError') {
            return { kind: 'mic-unavailable', message: 'Nie znaleźliśmy mikrofonu. Podłącz go i spróbuj ponownie.' }
        }
        return {
            kind: 'mic-unavailable',
            message: 'Mikrofon jest niedostępny (może używa go inna aplikacja). Spróbuj ponownie.',
        }
    }
}

// Parametr narzędzia: tablica id albo tekst z id po przecinku (kontrakt §6)
function parseEventIds(value: unknown): string[] {
    const list = Array.isArray(value) ? value : typeof value === 'string' ? value.split(',') : []
    const ids = list.map((id) => String(id).trim()).filter(Boolean)
    return [...new Set(ids)]
}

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

    // Rodzaj bieżącej sesji: 'voice' (mikrofon + głos) albo 'text' (czat bez dźwięku). null = brak sesji.
    const [mode, setMode] = useState<AgentMode | null>(null)
    // Wiadomość wpisana przed połączeniem – wysyłamy ją, gdy sesja tekstowa się połączy
    const pendingTextRef = useRef<string | null>(null)
    // Wysłane przez nas wiadomości – jeśli SDK odeśle je jako wypowiedź użytkownika, nie dublujemy
    const sentTextsRef = useRef<string[]>([])
    const sendUserMessageRef = useRef<(text: string) => void>(() => {})

    const conversation = useConversation({
        // Każde narzędzie typu Client skonfigurowane w agencie musi być tu zarejestrowane
        clientTools: { showEventsOnMap, showPlanOnMap },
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
            setError(CONNECTION_ERROR)
        },
        onDisconnect: (details: DisconnectionDetails) => {
            setPreparing(null)
            setMode(null)
            pendingTextRef.current = null
            if (details.reason === 'error') {
                setError({
                    kind: 'interrupted',
                    message: 'Rozmowa została nieoczekiwanie przerwana. Możesz rozpocząć nową.',
                })
            } else if (details.reason === 'agent') {
                setNotice('Asystent zakończył rozmowę.')
            }
        },
    })

    const { status, isSpeaking, isMuted, setMuted, startSession, endSession, sendUserMessage } = conversation
    const isActive = status === 'connected'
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
    // Historia wiadomości zostaje w panelu przy przełączaniu trybów.
    const start = useCallback(async (kind: AgentMode = 'voice') => {
        if (preparing || status === 'connecting') return
        // Trwa sesja innego rodzaju (np. czat → głos): kończymy ją i zaczynamy nową
        if (status === 'connected') {
            if (mode === kind) return
            await endSession()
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
        let signedUrl: string
        try {
            signedUrl = await fetchSignedUrl()
        } catch (caught) {
            if (cancelled()) return
            setPreparing(null)
            setError(caught instanceof VoiceServiceError ? caught.voiceError : CONNECTION_ERROR)
            return
        }

        if (cancelled()) return

        // Dalsze etapy (connecting → connected) raportuje SDK; błąd startu przychodzi przez onError
        setMode(kind)
        startSession({ signedUrl, textOnly: kind === 'text' })
    }, [preparing, status, mode, startSession, endSession])

    // Wiadomość tekstowa: w trwającej sesji (głosowej lub tekstowej) wysyłamy od razu,
    // bez sesji – zapamiętujemy ją i uruchamiamy czat tekstowy (wyśle się po połączeniu).
    const sendText = useCallback(
        (raw: string) => {
            const text = raw.trim()
            if (!text) return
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
            if (!preparing && status !== 'connecting') void start('text')
        },
        [status, preparing, sendUserMessage, start]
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
