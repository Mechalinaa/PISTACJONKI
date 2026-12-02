// Typy asystenta głosowego (ElevenLabs Conversational AI, docs/ELEVENLABS_AGENT.md §6).

import type { Event } from '../../discover/types/event'

// Etap rozmowy widoczny dla użytkownika.
// Przed połączeniem: prośba o mikrofon i pobranie signed URL; potem statusy z SDK.
export type VoicePhase =
    | 'idle' // brak rozmowy
    | 'requesting-mic' // przeglądarka pyta o zgodę na mikrofon
    | 'preparing' // pobieranie jednorazowego adresu z backendu
    | 'connecting' // SDK łączy się z ElevenLabs
    | 'listening' // rozmowa trwa, agent słucha
    | 'speaking' // rozmowa trwa, agent mówi

// Rodzaj sesji z agentem: rozmowa głosowa albo czat tekstowy (ten sam agent ElevenLabs)
export type AgentMode = 'voice' | 'text'

export type VoiceErrorKind =
    | 'mic-denied' // użytkownik lub przeglądarka odmówili dostępu
    | 'mic-unavailable' // brak mikrofonu albo przeglądarka nie obsługuje getUserMedia
    | 'rate-limited' // 429 RATE_LIMITED
    | 'daily-limit' // 429 DAILY_LIMIT_REACHED
    | 'unavailable' // 502 / 503 / 504 albo backend nieskonfigurowany
    | 'network' // brak połączenia z backendem
    | 'connection' // błąd połączenia z ElevenLabs
    | 'interrupted' // rozmowa przerwana nieoczekiwanie

export interface VoiceError {
    kind: VoiceErrorKind
    message: string
}

// Jedna wypowiedź w transkrypcji (kolejność = kolejność zdarzeń z SDK)
export interface TranscriptEntry {
    id: string
    role: 'user' | 'agent'
    text: string
    eventId: number // event_id z SDK – potrzebny do korekty przerwanej odpowiedzi agenta
}

// Plan dnia z narzędzia showPlanOnMap (pole mapPayload z make_plan, docs/ELEVENLABS_AGENT.md §6)
export interface VoicePlanStop {
    order: number // od 1
    eventId: string
    title: string
    start: string // "HH:mm"
    end: string
    lat: number | null
    lng: number | null
    url: string | null
}

export interface VoicePlanLeg {
    fromOrder: number // 0 = punkt startu
    toOrder: number
    mode: string // "walk" | "transit"
    minutes: number // szacunek
    mapsUrl: string | null
}

export interface VoicePlan {
    start: { label: string | null; lat: number; lng: number } | null // null = plan bez punktu startu
    stops: VoicePlanStop[]
    legs: VoicePlanLeg[]
    rainVariant: Event[] // wydarzenia wariantu na deszcz (pobrane z GET /api/events/{id})
}

// Blok kart z narzędzia display_recommended_events (jedno wywołanie = jeden blok w historii rozmowy)
export interface VoiceRecommendation {
    id: string
    afterIndex: number // liczba wiadomości w historii w chwili wywołania – tam wstawiamy karty
    eventIds: string[] // w kolejności od agenta
    status: 'loading' | 'ready' | 'empty' | 'error' | 'invalid'
    events: Event[] // pobrane wydarzenia, w kolejności eventIds (bez nieznalezionych)
    missingIds: string[] // id, których backend nie zna (404)
}

// Wydarzenie wskazane przez agenta narzędziem showEventsOnMap
export interface VoiceSuggestedEvent {
    event: Event
    hasLocation: boolean // false = brak venue.lat/lng → „brak lokalizacji”
}
