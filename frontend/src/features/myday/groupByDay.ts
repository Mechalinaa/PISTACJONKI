// Grupowanie listy „Mój dzień” według dni (strefa Europe/Warsaw).
//
// - osobna sekcja dla każdego dnia z wydarzeniami (bez pustych sekcji),
// - dni od najbliższego do najdalszego, w dniu – od najwcześniejszej godziny,
// - wydarzenie wielodniowe, które już trwa, pokazujemy pod dzisiejszym dniem,
// - wydarzenia, które już się skończyły, pomijamy.

import type { Event } from '../discover/types/event'
import { localeTag, t } from '../../i18n'

const TIME_ZONE = 'Europe/Warsaw'

export interface DayGroup {
    dateKey: string // RRRR-MM-DD
    label: string // „Dzisiaj – 2 grudnia”, „Piątek – 4 grudnia”
    events: Event[]
}

function dateKey(instant: Date): string {
    return new Intl.DateTimeFormat('en-CA', {
        timeZone: TIME_ZONE,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
    }).format(instant)
}

function addDays(key: string, days: number): string {
    const date = new Date(`${key}T12:00:00Z`)
    date.setUTCDate(date.getUTCDate() + days)
    return date.toISOString().slice(0, 10)
}

export function dayLabel(key: string, todayKey: string): string {
    const noon = new Date(`${key}T12:00:00Z`)
    const dayAndMonth = new Intl.DateTimeFormat(localeTag(), { timeZone: 'UTC', day: 'numeric', month: 'long' }).format(noon)
    if (key === todayKey) return t('myDay.today', { date: dayAndMonth })
    if (key === addDays(todayKey, 1)) return t('myDay.tomorrow', { date: dayAndMonth })
    const weekday = new Intl.DateTimeFormat(localeTag(), { timeZone: 'UTC', weekday: 'long' }).format(noon)
    return `${weekday.charAt(0).toUpperCase()}${weekday.slice(1)} – ${dayAndMonth}`
}

// Koniec wydarzenia; bez końca – jego początek
function endOf(event: Event): number {
    return Date.parse(event.end ?? event.start)
}

export function groupByDay(events: Event[], now: Date = new Date()): DayGroup[] {
    const todayKey = dateKey(now)
    const groups = new Map<string, Event[]>()

    for (const event of events) {
        const startKey = dateKey(new Date(event.start))
        const endKey = dateKey(new Date(endOf(event)))
        // Skończone wcześniej niż dziś – pomijamy
        if (endKey < todayKey) continue
        // Już trwa (zaczęło się przed dzisiaj) – dzisiaj
        const key = startKey < todayKey ? todayKey : startKey
        const list = groups.get(key) ?? []
        list.push(event)
        groups.set(key, list)
    }

    return [...groups.entries()]
        .sort(([a], [b]) => a.localeCompare(b))
        .map(([key, list]) => ({
            dateKey: key,
            label: dayLabel(key, todayKey),
            events: [...list].sort((a, b) => sortKey(a, key) - sortKey(b, key) || a.title.localeCompare(b.title, localeTag())),
        }))
}

// W dniu sekcji: wydarzenia trwające od wcześniejszych dni i bez godziny – na początku, potem po godzinie
function sortKey(event: Event, key: string): number {
    if (event.timeKnown === false) return -1
    const start = Date.parse(event.start)
    return dateKey(new Date(start)) < key ? -1 : start
}
