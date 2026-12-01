// Odczyt pola mapPayload z narzędzia showPlanOnMap (kontrakt: docs/ELEVENLABS_AGENT.md §6).
// Wejście to string z JSON-em albo obiekt. Niepoprawne dane → null, bez wyjątku.

import type { VoicePlanLeg, VoicePlanStop } from '../types/voice'

type Raw = Record<string, unknown>

const isObject = (value: unknown): value is Raw => typeof value === 'object' && value !== null && !Array.isArray(value)
const num = (value: unknown): number | null => (typeof value === 'number' && Number.isFinite(value) ? value : null)
const text = (value: unknown): string | null => (typeof value === 'string' && value.trim() ? value : null)
// Linki trafiają do href – przyjmujemy tylko http(s)
const httpUrl = (value: unknown): string | null => {
    const candidate = text(value)
    return candidate && /^https?:\/\//i.test(candidate.trim()) ? candidate.trim() : null
}

export interface ParsedPlanPayload {
    start: { label: string | null; lat: number; lng: number } | null
    stops: VoicePlanStop[]
    legs: VoicePlanLeg[]
    rainVariantEventIds: string[]
}

export function parsePlanPayload(input: unknown): ParsedPlanPayload | null {
    let payload: unknown = input
    if (typeof input === 'string') {
        try {
            payload = JSON.parse(input)
        } catch {
            return null
        }
    }
    if (!isObject(payload) || !Array.isArray(payload.stops)) return null

    const rawStart = payload.start
    const startLat = isObject(rawStart) ? num(rawStart.lat) : null
    const startLng = isObject(rawStart) ? num(rawStart.lng) : null
    const start =
        isObject(rawStart) && startLat !== null && startLng !== null
            ? { label: text(rawStart.label), lat: startLat, lng: startLng }
            : null

    const stops: VoicePlanStop[] = payload.stops
        .filter(isObject)
        .map((stop) => ({
            order: num(stop.order) ?? 0,
            eventId: text(stop.eventId) ?? '',
            title: text(stop.title) ?? 'Wydarzenie',
            start: text(stop.start) ?? '',
            end: text(stop.end) ?? '',
            lat: num(stop.lat),
            lng: num(stop.lng),
            url: httpUrl(stop.url),
        }))
        .filter((stop) => stop.order > 0)
        .sort((a, b) => a.order - b.order)

    const legs: VoicePlanLeg[] = (Array.isArray(payload.legs) ? payload.legs : [])
        .filter(isObject)
        .map((leg) => ({
            fromOrder: num(leg.fromOrder) ?? 0,
            toOrder: num(leg.toOrder) ?? 0,
            mode: text(leg.mode) ?? '',
            minutes: num(leg.minutes) ?? 0,
            mapsUrl: httpUrl(leg.mapsUrl),
        }))
        .filter((leg) => leg.toOrder > 0)

    const rainVariantEventIds = (Array.isArray(payload.rainVariantEventIds) ? payload.rainVariantEventIds : [])
        .map((id) => text(id))
        .filter((id): id is string => id !== null)

    return { start, stops, legs, rainVariantEventIds }
}
