// Typy wspólnych map (Leaflet + OpenStreetMap).
// Niezależne od asystenta głosowego: VoicePlan oraz mapPayload z make_plan / POST /api/plans
// (docs/ELEVENLABS_AGENT.md §6) pasują do MapPlan bez konwersji.

import type { Event } from '../../features/discover/types/event'

export interface MapPoint {
    lat: number
    lng: number
}

// Punkt startu (np. dzielnica albo lokalizacja urządzenia). label: null = nie znamy nazwy.
export interface MapStartPoint extends MapPoint {
    label?: string | null
}

export interface MapPlanStop {
    order: number // od 1
    title: string
    start: string // "HH:mm" albo ""
    end: string
    lat: number | null // null = brak lokalizacji → nie ma pinezki, zostaje na liście
    lng: number | null
    url: string | null
    eventId?: string
}

export interface MapPlanLeg {
    fromOrder: number // 0 = punkt startu
    toOrder: number
    mode: string // "walk" | "transit"
    minutes: number // szacunek; 0 = nie znamy
    mapsUrl: string | null
}

export interface MapPlan {
    start: MapStartPoint | null
    stops: MapPlanStop[]
    legs: MapPlanLeg[]
    rainVariant?: Event[] // wydarzenia wariantu na deszcz (opcjonalnie)
}

// Wydarzenia zgrupowane po identycznych współrzędnych – jedna pinezka na miejsce
export interface EventPlace extends MapPoint {
    key: string
    number: number // numer pinezki (od 1) – ten sam na liście obok mapy
    venueName: string
    events: Event[]
}
