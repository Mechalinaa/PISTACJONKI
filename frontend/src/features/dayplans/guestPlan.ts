// Plan dnia gościa (bez konta): lista wydarzeń w localStorage tej przeglądarki.
// Zalogowany użytkownik ma plan na koncie (/api/day-plans, „Mój dzień”) – ten moduł go nie dotyczy.
// Dodają: przycisk na karcie w rozmowie z agentem i narzędzia klienta agenta (add/remove_event_*_guest_plan).

import { useSyncExternalStore } from 'react'

import type { Event } from '../discover/types/event'
import type { DayPlanItemInput } from './dayPlanTypes'

const STORAGE_KEY = 'smartapp.guestPlan'
// Dojazdy komunikacją do planu gościa („Jadę komunikacją”): { [RRRR-MM-DD]: GuestTransitDay }
const TRANSIT_KEY = 'smartapp.guestPlan.transit'
const TIME_ZONE = 'Europe/Warsaw'

export interface GuestPlanEntry {
    eventId: string
    title: string
    start: string // ISO z offsetem
    end: string | null
    timeKnown: boolean
    place: string | null
    address: string | null
    cost: number | null // null = nieznana cena
    url: string | null
}

export interface GuestTransitDay {
    origin: { label: string; lat: number; lon: number }
    bufferMinutes: number
    items: DayPlanItemInput[] // punkty TRANSIT (z trasą w polu route)
    warnings: string[]
    eventIds: string[] // wydarzenia, dla których liczono trasy (zmiana planu = trasy do przeliczenia)
}

export interface GuestPlanDay {
    dateKey: string // RRRR-MM-DD
    label: string // „środa, 9 grudnia”
    items: DayPlanItemInput[]
    transit: GuestTransitDay | null
}

function read(): GuestPlanEntry[] {
    try {
        const parsed = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '[]')
        return Array.isArray(parsed) ? parsed.filter((entry) => typeof entry?.eventId === 'string') : []
    } catch {
        return []
    }
}

function readTransit(): Record<string, GuestTransitDay> {
    try {
        const parsed = JSON.parse(localStorage.getItem(TRANSIT_KEY) ?? '{}')
        return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {}
    } catch {
        return {}
    }
}

let entries: GuestPlanEntry[] = read()
let transit: Record<string, GuestTransitDay> = readTransit()
const listeners = new Set<() => void>()

function write(next: GuestPlanEntry[]) {
    entries = next
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next))
    listeners.forEach((listener) => listener())
}

function writeTransit(next: Record<string, GuestTransitDay>) {
    transit = next
    localStorage.setItem(TRANSIT_KEY, JSON.stringify(next))
    listeners.forEach((listener) => listener())
}

export function getGuestTransit(): Record<string, GuestTransitDay> {
    return transit
}

export function setGuestTransit(dateKey: string, day: GuestTransitDay) {
    writeTransit({ ...transit, [dateKey]: day })
}

export function clearGuestTransit(dateKey: string) {
    if (!(dateKey in transit)) return
    const next = { ...transit }
    delete next[dateKey]
    writeTransit(next)
}

// Inna karta przeglądarki zmieniła plan
if (typeof window !== 'undefined') {
    window.addEventListener('storage', (event) => {
        if (event.key !== STORAGE_KEY && event.key !== TRANSIT_KEY) return
        entries = read()
        transit = readTransit()
        listeners.forEach((listener) => listener())
    })
}

export function subscribeGuestPlan(listener: () => void): () => void {
    listeners.add(listener)
    return () => listeners.delete(listener)
}

export function getGuestPlan(): GuestPlanEntry[] {
    return entries
}

export function isInGuestPlan(eventId: string): boolean {
    return entries.some((entry) => entry.eventId === eventId)
}

export function toGuestEntry(event: Event): GuestPlanEntry {
    const { price } = event
    const cost = price.isFree ? 0 : (price.min ?? null)
    return {
        eventId: event.id,
        title: event.title,
        start: event.start,
        end: event.end,
        timeKnown: event.timeKnown !== false,
        place: event.venue.name || null,
        address: event.venue.address,
        cost,
        url: event.url || null,
    }
}

// true = dodano, false = już było w planie
export function addToGuestPlan(event: Event): boolean {
    if (isInGuestPlan(event.id)) return false
    write([...entries, toGuestEntry(event)])
    return true
}

// Zwraca usunięty wpis (null = nie było go w planie)
export function removeFromGuestPlan(eventId: string): GuestPlanEntry | null {
    const removed = entries.find((entry) => entry.eventId === eventId) ?? null
    if (removed) write(entries.filter((entry) => entry.eventId !== eventId))
    return removed
}

export function clearGuestPlan() {
    write([])
    writeTransit({})
}

function dateKey(iso: string): string {
    return new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE }).format(new Date(iso))
}

function hhmm(iso: string): string {
    return new Intl.DateTimeFormat('pl-PL', { timeZone: TIME_ZONE, hour: '2-digit', minute: '2-digit' }).format(new Date(iso))
}

export function describeEntry(entry: GuestPlanEntry): string {
    const day = new Intl.DateTimeFormat('pl-PL', { timeZone: TIME_ZONE, weekday: 'long', day: 'numeric', month: 'long' }).format(
        new Date(entry.start)
    )
    return `„${entry.title}” (${day}${entry.timeKnown ? `, ${hhmm(entry.start)}` : ''})`
}

// Wpisy jako punkty osi czasu (PlanTimeline), pogrupowane po dniach i posortowane po godzinie
export function groupGuestPlan(list: GuestPlanEntry[], transitByDay: Record<string, GuestTransitDay> = {}): GuestPlanDay[] {
    const sorted = [...list].sort((a, b) => a.start.localeCompare(b.start))
    const days = new Map<string, GuestPlanDay>()
    for (const entry of sorted) {
        const key = dateKey(entry.start)
        if (!days.has(key)) {
            const label = new Intl.DateTimeFormat('pl-PL', { timeZone: 'UTC', weekday: 'long', day: 'numeric', month: 'long' }).format(
                new Date(`${key}T12:00:00Z`)
            )
            days.set(key, { dateKey: key, label, items: [], transit: null })
        }
        const sameDayEnd = entry.end && dateKey(entry.end) === key
        days.get(key)!.items.push({
            type: 'EVENT',
            title: entry.title,
            description: null,
            startTime: entry.timeKnown ? hhmm(entry.start) : '',
            endTime: entry.timeKnown && sameDayEnd ? hhmm(entry.end!) : '',
            location: entry.place,
            address: entry.address,
            estimatedCost: entry.cost,
            travelTimeMinutes: null,
            eventId: entry.eventId,
            url: entry.url,
        })
    }
    // Dojazdy aktualne tylko dla tych samych wydarzeń; po zmianie planu panel prosi o ponowne wyznaczenie
    for (const day of days.values()) {
        const saved = transitByDay[day.dateKey]
        const ids = day.items.map((item) => item.eventId).filter(Boolean).sort().join(',')
        if (saved && [...saved.eventIds].sort().join(',') === ids) {
            day.transit = saved
            day.items = [...day.items, ...saved.items].sort((a, b) => a.startTime.localeCompare(b.startTime) || (a.type === 'TRANSIT' ? -1 : 1))
        }
    }
    return [...days.values()].sort((a, b) => a.dateKey.localeCompare(b.dateKey))
}

export function useGuestPlan(): GuestPlanEntry[] {
    return useSyncExternalStore(subscribeGuestPlan, getGuestPlan)
}

export function useGuestTransit(): Record<string, GuestTransitDay> {
    return useSyncExternalStore(subscribeGuestPlan, getGuestTransit)
}
