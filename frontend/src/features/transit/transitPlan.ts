// Trasy jako punkty planu dnia (TRANSIT) – to samo, co backend robi dla zalogowanego (DayPlanTransitService),
// tu dla planu gościa w localStorage. Godziny HH:mm w strefie Europe/Warsaw.

import type { DayPlanItemInput } from '../dayplans/dayPlanTypes'
import { fromMinutes, toMinutes } from '../dayplans/planEditing'
import type { ChainLeg, ChainResult, ChainStopInput, PlannedRoute, TransitItinerary, TransitLeg } from './transitTypes'

const TIME_ZONE = 'Europe/Warsaw'

export function hhmm(iso: string): string {
    return new Intl.DateTimeFormat('pl-PL', { timeZone: TIME_ZONE, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(iso))
}

const MODE_NAMES: Record<string, string> = {
    TRAM: 'tramwaj',
    BUS: 'autobus',
    RAIL: 'pociąg',
    FERRY: 'tramwaj wodny',
    TROLLEYBUS: 'trolejbus',
    WALK: 'pieszo',
}

export function modeName(mode: string): string {
    return MODE_NAMES[mode] ?? mode.toLowerCase()
}

export function lineLabel(leg: TransitLeg): string {
    return leg.mode === 'WALK' ? 'Pieszo' : `${modeName(leg.mode)}${leg.line ? ` ${leg.line}` : ''}`
}

// „17:24 pieszo 350 m (4 min) do: Jaśkowa Dolina 02 · 17:28 tramwaj 6 (kier. Oliwa) z: … → … (17 min)”
export function describeSteps(itinerary: TransitItinerary): string {
    return itinerary.legs
        .filter((leg) => !(leg.mode === 'WALK' && leg.durationMin === 0 && leg.distanceM < 30))
        .map((leg) => {
            const at = `${hhmm(leg.start)} `
            if (leg.mode === 'WALK') return `${at}pieszo ${leg.distanceM} m (${leg.durationMin} min) do: ${leg.toName}`
            const direction = leg.headsign ? ` (kier. ${leg.headsign})` : ''
            const delay = leg.delayMin && leg.delayMin > 0 ? `, opóźnienie ${leg.delayMin} min` : ''
            return `${at}${modeName(leg.mode)}${leg.line ? ` ${leg.line}` : ''}${direction} z: ${leg.fromName} → ${leg.toName} (${leg.durationMin} min${delay})`
        })
        .join(' · ')
}

export function routeToItem(route: PlannedRoute): DayPlanItemInput {
    const it = route.itinerary
    const start = hhmm(it.departure)
    let end = hhmm(it.arrival)
    if (end <= start) end = fromMinutes(toMinutes(start) + 1) // przejazd krótszy niż minuta
    return {
        type: 'TRANSIT',
        title: `Dojazd: ${it.summary}`,
        description: describeSteps(it).slice(0, 1000),
        startTime: start,
        endTime: end,
        location: `${route.from.label} → ${route.to.label}`,
        address: null,
        estimatedCost: null,
        travelTimeMinutes: it.durationMin,
        eventId: null,
        url: null,
        route: JSON.stringify(route),
    }
}

// Tylko dojazdy, na które zdążysz – spóźnione nachodziłyby na poprzedni punkt (zostają ostrzeżeniem)
export function chainToItems(chain: ChainResult): DayPlanItemInput[] {
    return chain.legs.filter((leg): leg is ChainLeg & { route: PlannedRoute } => leg.status === 'OK' && leg.route !== null).map((leg) => routeToItem(leg.route))
}

// Punkty planu (bez TRANSIT) -> punkty łańcucha: wydarzenia z godzinami z planu,
// najwcześniejszy odjazd = koniec poprzedniego punktu (np. posiłku)
export function stopsFromItems(items: DayPlanItemInput[]): ChainStopInput[] {
    const base = items.filter((item) => item.type !== 'TRANSIT')
    const stops: ChainStopInput[] = []
    base.forEach((item, index) => {
        if (item.type !== 'EVENT' || !item.eventId) return
        stops.push({
            eventId: item.eventId,
            title: item.title,
            start: item.startTime || null,
            end: item.endTime || null,
            availableFrom: index > 0 ? base[index - 1].endTime || null : null,
        })
    })
    return stops
}

export function parseRoute(route: string | null | undefined): PlannedRoute | null {
    if (!route) return null
    try {
        const parsed = JSON.parse(route) as PlannedRoute
        return parsed?.itinerary?.legs ? parsed : null
    } catch {
        return null
    }
}

// Zdanie dla agenta (narzędzie klienta planu gościa)
export function chainSummary(chain: ChainResult): string {
    const parts: string[] = []
    for (const leg of chain.legs) {
        if (leg.status === 'OK' && leg.route) {
            const it = leg.route.itinerary
            parts.push(`Na „${leg.title}”: wyjdź o ${hhmm(it.departure)}, ${it.summary.toLowerCase()}, na miejscu o ${hhmm(it.arrival)}.`)
        } else if (leg.status === 'SAME_PLACE') {
            parts.push(`„${leg.title}” jest w tym samym miejscu – bez dojazdu.`)
        }
    }
    parts.push(...chain.warnings)
    if (chain.legs.some((leg) => leg.status === 'LATE')) parts.push('Uwaga: nie na każde wydarzenie zdążysz – zaproponuj zmianę planu.')
    return parts.join(' ')
}
