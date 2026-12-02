// Silnik dopasowania trybu „Dopasuj do mnie”.
//
// Wejście: profil połączony z POST /api/profiles/combined (osoba, podopieczny albo grupa)
// i wydarzenia z GET /api/events. Etykiety profilu niosą maszynowy opis dopasowania
// (eventMapping, docs/PROFILES_API.md §5) – oceniamy go na polach wydarzenia z EVENT_SCHEMA.md.
//
// Zasady (docs/PROFILES_API.md §5 i §8):
//  - zainteresowania (INTEREST): wydarzenie musi pasować do CO NAJMNIEJ JEDNEGO – inaczej nie pokazujemy go;
//  - potrzeby (NEED, matchable): wartość false w danych WYKLUCZA wydarzenie; null = „nie wiadomo” –
//    wydarzenie zostaje z ostrzeżeniem, nigdy nie udajemy, że warunek jest spełniony;
//  - potrzeby bez odpowiednika w danych (unmatchableNeeds): tylko komunikat „sprawdź u organizatora”;
//  - preferencje (PREFERENCE): miękkie – wpływają wyłącznie na kolejność.
// Niczego nie zgadujemy z tytułu ani opisu wydarzenia.

import type { CombinedLabelRef, CombinedProfile, EventMapping, EventMappingCondition } from '../../profiles/types/profile'
import type { Event } from '../types/event'
import { t } from '../../../i18n'

// Wynik oceny warunku: spełniony / niespełniony / brak danych w wydarzeniu
export type Verdict = 'yes' | 'no' | 'unknown'

const TIME_ZONE = 'Europe/Warsaw'

// Godzina lokalna startu – tylko gdy źródło ją podało (timeKnown)
function startHour(event: Event): number | null {
    if (!event.timeKnown) return null
    const hour = new Intl.DateTimeFormat('en-GB', { timeZone: TIME_ZONE, hour: '2-digit', hourCycle: 'h23' }).format(
        new Date(event.start)
    )
    return Number(hour)
}

// Wartość pola wydarzenia po ścieżce z eventMapping (np. "accessibility.wheelchair")
function fieldValue(event: Event, path: string): unknown {
    let current: unknown = event
    for (const part of path.split('.')) {
        if (current === null || typeof current !== 'object') return undefined
        current = (current as Record<string, unknown>)[part]
    }
    return current
}

const normalize = (value: string) => value.trim().toLowerCase()

function evaluateCondition(event: Event, field: string, condition: EventMappingCondition): Verdict {
    // Przedział godzin [min, max) – tylko dla wydarzeń ze znaną godziną
    if (field === 'start.hour' && typeof condition === 'object' && !Array.isArray(condition)) {
        const hour = startHour(event)
        if (hour === null) return 'unknown'
        return hour >= condition.min && hour < condition.max ? 'yes' : 'no'
    }

    const value = fieldValue(event, field)

    // { "pole": true/false } – null w danych = nie wiadomo (to NIE jest false)
    if (typeof condition === 'boolean') {
        if (value === null || value === undefined) return 'unknown'
        return value === condition ? 'yes' : 'no'
    }

    // { "pole": ["a", "b"] } – wartość należy do listy; dla tablic wystarczy wspólny element
    if (Array.isArray(condition)) {
        const wanted = condition.map(normalize)
        if (Array.isArray(value)) {
            return value.some((item) => typeof item === 'string' && wanted.includes(normalize(item))) ? 'yes' : 'no'
        }
        if (typeof value === 'string') return wanted.includes(normalize(value)) ? 'yes' : 'no'
        return 'unknown'
    }

    return 'unknown'
}

// Ocena całego eventMapping: klucze = AND, anyOf = OR, {} = brak odpowiednika w danych
export function evaluateMapping(event: Event, mapping: EventMapping): Verdict {
    const verdicts: Verdict[] = []

    for (const [field, condition] of Object.entries(mapping)) {
        if (field === 'anyOf' || condition === undefined) continue
        verdicts.push(evaluateCondition(event, field, condition as EventMappingCondition))
    }

    if (mapping.anyOf && mapping.anyOf.length > 0) {
        const branches = mapping.anyOf.map((branch) => evaluateMapping(event, branch))
        verdicts.push(branches.includes('yes') ? 'yes' : branches.every((v) => v === 'no') ? 'no' : 'unknown')
    }

    if (verdicts.length === 0) return 'unknown'
    if (verdicts.includes('no')) return 'no'
    if (verdicts.every((v) => v === 'yes')) return 'yes'
    return 'unknown'
}

// Dlaczego wydarzenie zostało zaproponowane
export interface EventMatch {
    interests: { name: string; count: number }[] // dopasowane zainteresowania (count = ilu osobom)
    preferences: string[] // spełnione miękkie preferencje
    unconfirmedNeeds: string[] // potrzeby, których dane wydarzenia nie potwierdzają (null)
    score: number
}

export interface MatchResult {
    events: Event[] // tylko dopasowane, w kolejności rekomendacji
    matches: Map<string, EventMatch>
    excludedByNeeds: number // wykluczone, bo dane jednoznacznie przeczą potrzebie
}

export function hasInterests(profile: CombinedProfile): boolean {
    return profile.interests.all.length > 0
}

export function matchEvents(events: Event[], profile: CombinedProfile): MatchResult {
    const matches = new Map<string, EventMatch>()
    const kept: Event[] = []
    let excludedByNeeds = 0
    const hardNeeds: CombinedLabelRef[] = profile.needs.filter((need) => need.matchable)

    for (const event of events) {
        // 1. Zainteresowania – warunek konieczny trybu „Dopasuj do mnie”
        const interests = profile.interests.all
            .filter((interest) => evaluateMapping(event, interest.eventMapping) === 'yes')
            .map((interest) => ({ name: interest.name, count: interest.count }))
        if (interests.length === 0) continue

        // 2. Potrzeby – twarde warunki: false wyklucza, null = nie można potwierdzić
        let excluded = false
        const unconfirmedNeeds: string[] = []
        for (const need of hardNeeds) {
            const verdict = evaluateMapping(event, need.eventMapping)
            if (verdict === 'no') excluded = true
            else if (verdict === 'unknown') unconfirmedNeeds.push(need.name)
        }
        if (excluded) {
            excludedByNeeds++
            continue
        }

        // 3. Preferencje – miękkie, tylko do kolejności
        const preferences = profile.preferences
            .filter((preference) => preference.matchable && evaluateMapping(event, preference.eventMapping) === 'yes')
            .map((preference) => preference.name)

        const interestScore = interests.reduce((sum, interest) => sum + interest.count, 0)
        matches.set(event.id, {
            interests,
            preferences,
            unconfirmedNeeds,
            score: interestScore * 10 + preferences.length,
        })
        kept.push(event)
    }

    kept.sort((a, b) => {
        const diff = (matches.get(b.id)?.score ?? 0) - (matches.get(a.id)?.score ?? 0)
        return diff !== 0 ? diff : Date.parse(a.start) - Date.parse(b.start)
    })

    return { events: kept, matches, excludedByNeeds }
}

// Krótkie „dlaczego” na karcie wydarzenia
export function describeEventMatch(match: EventMatch, isGroup: boolean): string {
    const interests = match.interests
        .map((interest) => (isGroup && interest.count > 1 ? t('match.interestCount', { name: interest.name, count: interest.count }) : interest.name))
        .join(', ')
    const preferences = match.preferences.length > 0 ? t('match.preferences', { list: match.preferences.join(', ') }) : ''
    return t('match.interests', { list: interests }) + preferences
}

// ---------- Wyszukiwanie tekstowe (tryb „Odkrywaj wszystko”) ----------

const STOP_WORDS = new Set(['dla', 'oraz', 'czy', 'lub', 'the', 'and', 'wydarzenia', 'wydarzenie', 'wydarzeń'])

const fold = (text: string) =>
    text
        .toLowerCase()
        .normalize('NFD')
        .replace(/[̀-ͯ]/g, '')
        .replace(/ł/g, 'l')

// Proste dopasowanie bez pełnej lematyzacji: dłuższe słowa porównujemy po początku
// (np. „jazzowy” → „jazz”, „ceramiczne” → „cerami”), wszystkie słowa muszą wystąpić.
function searchStems(query: string): string[] {
    return fold(query)
        .split(/[^a-z0-9]+/)
        .filter((word) => word.length >= 3 && !STOP_WORDS.has(word))
        .map((word) => (word.length <= 5 ? word : word.slice(0, Math.max(4, word.length - 4))))
}

export function searchEvents(events: Event[], query: string): Event[] {
    const stems = searchStems(query)
    if (stems.length === 0) return events
    return events.filter((event) => {
        const haystack = fold(
            [
                event.title,
                event.description ?? '',
                event.venue.name,
                event.venue.address ?? '',
                event.organizer ?? '',
                event.tags.join(' '),
            ].join(' ')
        )
        return stems.every((stem) => haystack.includes(stem))
    })
}
