// Komunikacja miejska (OTP + GTFS ZTM Gdańsk) – kontrakt: docs/TRANSIT_API.md. Godziny ISO z offsetem (Europe/Warsaw).

export interface TransitPlace {
    label: string
    lat: number
    lon: number
}

export interface TransitLeg {
    mode: string // WALK, BUS, TRAM, RAIL…
    line: string | null
    headsign: string | null
    fromName: string
    toName: string
    fromLat: number
    fromLon: number
    toLat: number
    toLon: number
    start: string
    end: string
    durationMin: number
    distanceM: number
    realTime: boolean
    delayMin: number | null
    geometry: string | null // encoded polyline
}

export interface TransitItinerary {
    departure: string
    arrival: string
    durationMin: number
    walkMin: number
    walkDistanceM: number
    transfers: number
    summary: string
    legs: TransitLeg[]
}

export interface PlannedRoute {
    from: TransitPlace
    to: TransitPlace
    itinerary: TransitItinerary
}

export type LegStatus = 'OK' | 'LATE' | 'NO_ROUTE' | 'SAME_PLACE' | 'UNKNOWN_TIME'

export interface ChainLeg {
    index: number
    eventId: string | null
    title: string
    eventStart: string | null
    status: LegStatus
    route: PlannedRoute | null
    alternatives: TransitItinerary[]
    slackMin: number | null
    lateMin: number | null
    warning: string | null
}

export interface ChainResult {
    origin: TransitPlace
    date: string
    bufferMinutes: number
    allOnTime: boolean
    legs: ChainLeg[]
    warnings: string[]
}

// Wejście punktu startowego: adres / dzielnica albo współrzędne z geolokalizacji
export type OriginInput = { address: string } | { lat: number; lon: number; label?: string }

export interface ChainStopInput {
    eventId?: string | null
    title?: string
    start?: string | null // HH:mm
    end?: string | null
    availableFrom?: string | null
}
