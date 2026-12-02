import type { Event } from '../../features/discover/types/event'
import type { EventPlace, MapPlan, MapPlanLeg, MapPlanStop, MapPoint } from './types'
import { t } from '../../i18n'

export const GDANSK_CENTER: [number, number] = [54.352, 18.646]
export const DEFAULT_ZOOM = 12

export const OSM_TILE_URL = 'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png'
export const OSM_ATTRIBUTION =
    '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors'

// Nazwa sposobu przejazdu w języku interfejsu (map.legModes.*); nieznany tryb – bez zmian
export function legModeLabel(mode: string): string {
    return mode === 'walk' || mode === 'transit' ? t(`map.legModes.${mode}`) : mode
}

export function placeKey(lat: number, lng: number): string {
    return `${lat.toFixed(6)},${lng.toFixed(6)}`
}

// Grupuje wydarzenia po identycznych współrzędnych (kolejność = kolejność wejścia).
// Wydarzenia bez lat/lng trafiają do withoutLocation – NIE dostają zgadywanej pozycji.
export function groupEventsByPlace(events: Event[]): { places: EventPlace[]; withoutLocation: Event[] } {
    const byKey = new Map<string, EventPlace>()
    const withoutLocation: Event[] = []

    for (const event of events) {
        const { lat, lng } = event.venue
        if (lat === null || lng === null) {
            withoutLocation.push(event)
            continue
        }
        const key = placeKey(lat, lng)
        const place = byKey.get(key)
        if (place) place.events.push(event)
        else byKey.set(key, { key, lat, lng, number: byKey.size + 1, venueName: event.venue.name, events: [event] })
    }

    return { places: [...byKey.values()], withoutLocation }
}

// A, B, …, Z, AA, AB… – etykiety pinezek, gdy numery są zajęte przez plan
export function letterLabel(number: number): string {
    let n = number
    let label = ''
    while (n > 0) {
        const rest = (n - 1) % 26
        label = String.fromCharCode(65 + rest) + label
        n = Math.floor((n - 1) / 26)
    }
    return label
}

export function formatDistance(km: number): string {
    return `${km.toFixed(1).replace('.', ',')} km`
}

export function osmLink(point: MapPoint): string {
    return `https://www.openstreetmap.org/?mlat=${point.lat}&mlon=${point.lng}#map=17/${point.lat}/${point.lng}`
}

export function prefersReducedMotion(): boolean {
    return typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
}

export type PlaceLabels = 'number' | 'letter' | 'rain'

// number: 1, 2… · letter: A, B… (gdy numery zajmuje plan) · rain: ☂1, ☂2… (wariant na deszcz)
export function placeLabel(place: EventPlace, labels: PlaceLabels = 'number'): string {
    if (labels === 'letter') return letterLabel(place.number)
    if (labels === 'rain') return `☂${place.number}`
    return String(place.number)
}

// "ok. 18 min komunikacją (szacunek)"
export function describeLeg(leg: MapPlanLeg): string {
    const mode = legModeLabel(leg.mode)
    return leg.minutes > 0 ? t('map.legWithTime', { minutes: leg.minutes, mode }) : t('map.legNoTime', { mode })
}

export function stopTime(stop: MapPlanStop): string {
    return [stop.start, stop.end].filter(Boolean).join('–')
}

export function stopPoint(stop: MapPlanStop): MapPoint | null {
    return stop.lat !== null && stop.lng !== null ? { lat: stop.lat, lng: stop.lng } : null
}

// Punkty planu (start + przystanki z lat/lng) – do dopasowania widoku
export function planPoints(plan: MapPlan | null): MapPoint[] {
    if (!plan) return []
    const points: MapPoint[] = plan.start ? [{ lat: plan.start.lat, lng: plan.start.lng }] : []
    for (const stop of plan.stops) {
        const point = stopPoint(stop)
        if (point) points.push(point)
    }
    return points
}
