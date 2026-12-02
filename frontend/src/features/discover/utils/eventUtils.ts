import type {
    Event,
    EventCategory,
    EventPrice,
    EventQuery,
} from '../types/event'

// ============================================================
// Słowniki – wartości zgodne z backendem, etykiety po polsku
// ============================================================

export const CATEGORY_LABELS: Record<EventCategory, string> = {
    muzyka: 'Muzyka',
    teatr: 'Teatr',
    film: 'Film',
    wystawa: 'Wystawa',
    warsztaty: 'Warsztaty',
    sport: 'Sport',
    spacer: 'Spacer',
    spotkanie: 'Spotkanie',
    nauka: 'Nauka',
    taniec: 'Taniec',
    literatura: 'Literatura',
    inne: 'Inne',
}

export const ALL_CATEGORIES = Object.keys(CATEGORY_LABELS) as EventCategory[]

export const AUDIENCE_LABELS: Record<string, string> = {
    dzieci: 'Dzieci',
    mlodziez: 'Młodzież',
    dorosli: 'Dorośli',
    seniorzy: 'Seniorzy',
    rodziny: 'Rodziny',
    gluchi: 'Osoby g/Głuche',
}

export const LANGUAGE_LABELS: Record<string, string> = {
    pl: 'Polski',
    en: 'Angielski',
    uk: 'Ukraiński',
}

export function getCategoryLabel(category: string): string {
    return CATEGORY_LABELS[category as EventCategory] ?? category
}

export function getAudienceLabel(group: string): string {
    return AUDIENCE_LABELS[group] ?? group
}

export function getLanguageLabel(code: string): string {
    return LANGUAGE_LABELS[code] ?? code.toUpperCase()
}

// Polska odmiana: 1 wydarzenie, 2 wydarzenia, 5 wydarzeń, 22 wydarzenia
export function pluralizeEvents(count: number): string {
    const lastDigit = count % 10
    const lastTwoDigits = count % 100
    if (count === 1) return 'wydarzenie'
    if (lastDigit >= 2 && lastDigit <= 4 && !(lastTwoDigits >= 12 && lastTwoDigits <= 14)) {
        return 'wydarzenia'
    }
    return 'wydarzeń'
}

// ============================================================
// Daty i godziny (zawsze w strefie Europe/Warsaw)
// ============================================================

const TIME_ZONE = 'Europe/Warsaw'

// Dzisiejsza data w formacie RRRR-MM-DD (lokalnie)
export function getTodayDate(): string {
    return toDateKey(new Date())
}

// Zamienia Date na RRRR-MM-DD w strefie Warszawy
function toDateKey(date: Date): string {
    return new Intl.DateTimeFormat('en-CA', {
        timeZone: TIME_ZONE,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
    }).format(date)
}

// Przesunięcie strefy Europe/Warsaw względem UTC (w minutach) w danej chwili
function warsawOffsetMinutes(instant: number): number {
    const parts = new Intl.DateTimeFormat('en-US', {
        timeZone: TIME_ZONE,
        hourCycle: 'h23',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
    }).formatToParts(new Date(instant))
    const get = (type: Intl.DateTimeFormatPartTypes) => Number(parts.find((part) => part.type === type)?.value)
    const wallAsUtc = Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'), get('second'))
    return Math.round((wallAsUtc - Math.floor(instant / 1000) * 1000) / 60000)
}

// Buduje datę ISO 8601 z offsetem, np. 2026-12-01T12:00:00+01:00
// (backend wymaga offsetu w parametrach from / to).
// Godzina z formularza to czas w Gdańsku, więc offset liczymy dla Europe/Warsaw,
// a nie dla strefy urządzenia (telefon może mieć np. czas kijowski).
export function toIsoWithOffset(date: string, time: string): string {
    const wallAsUtc = Date.parse(`${date}T${time}:00Z`)
    let offsetMinutes = 0
    if (Number.isFinite(wallAsUtc)) {
        // Dwa kroki – poprawnie także w dniach zmiany czasu
        const guess = warsawOffsetMinutes(wallAsUtc)
        offsetMinutes = warsawOffsetMinutes(wallAsUtc - guess * 60000)
    }
    const sign = offsetMinutes >= 0 ? '+' : '-'
    const hours = String(Math.floor(Math.abs(offsetMinutes) / 60)).padStart(2, '0')
    const minutes = String(Math.abs(offsetMinutes) % 60).padStart(2, '0')
    return `${date}T${time}:00${sign}${hours}:${minutes}`
}

function formatTime(iso: string): string {
    return new Intl.DateTimeFormat('pl-PL', {
        timeZone: TIME_ZONE,
        hour: '2-digit',
        minute: '2-digit',
    }).format(new Date(iso))
}

function yearOf(iso: string): string {
    return new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE, year: 'numeric' }).format(new Date(iso))
}

// withYear: rok dopisujemy, gdy data nie jest z bieżącego roku albo zakres przechodzi przez Nowy Rok
// (bez roku „15 maja – 9 maja” wyglądało jak błąd, a to wystawa 2026–2027).
function formatDay(iso: string, withWeekday: boolean, withYear = false): string {
    return new Intl.DateTimeFormat('pl-PL', {
        timeZone: TIME_ZONE,
        weekday: withWeekday ? 'short' : undefined,
        day: 'numeric',
        month: 'long',
        year: withYear ? 'numeric' : undefined,
    }).format(new Date(iso))
}

// Czy wydarzenie trwa kilka dni (np. wystawa „4 marca – 16 grudnia”)
export function isMultiDay(event: Event): boolean {
    if (event.end === null) return false
    return toDateKey(new Date(event.start)) !== toDateKey(new Date(event.end))
}

// Data do pokazania na karcie
export function formatEventDate(event: Event): string {
    const thisYear = yearOf(new Date().toISOString())
    if (isMultiDay(event) && event.end !== null) {
        const withYear = yearOf(event.start) !== thisYear || yearOf(event.end) !== thisYear
        return `${formatDay(event.start, false, withYear)} – ${formatDay(event.end, false, withYear)}`
    }
    return formatDay(event.start, true, yearOf(event.start) !== thisYear)
}

// Godzina do pokazania – albo null, gdy jej nie znamy.
// Przy timeKnown === false start ma 00:00, którego NIE wolno pokazać.
export function formatEventTime(event: Event): string | null {
    if (!event.timeKnown) return null

    const startTime = formatTime(event.start)
    if (event.end !== null && !isMultiDay(event)) {
        return `${startTime}–${formatTime(event.end)}`
    }
    return startTime
}

// Dzień wyników zastępczych (fallback: true z GET /api/events).
// Backend zwraca wydarzenia z najbliższego dnia po końcu okna – także wielodniowe wystawy,
// które zaczęły się wcześniej. Dlatego dzień bierzemy z pierwszego wydarzenia, które zaczyna się
// po końcu okna; gdy takiego nie ma – z najwcześniejszego startu.
export function describeFallbackDay(events: Event[], windowEnd: string | undefined): string | null {
    if (events.length === 0) return null
    const end = windowEnd ? Date.parse(windowEnd) : Number.NEGATIVE_INFINITY
    const starts = events.map((event) => Date.parse(event.start)).sort((a, b) => a - b)
    const day = starts.find((start) => start >= end) ?? starts[0]
    return formatDay(new Date(day).toISOString(), true)
}

// ============================================================
// Cena
// ============================================================

// Zwraca tekst ceny. Nie zgadujemy: brak danych = „Brak danych o cenie”.
export function formatPrice(price: EventPrice): string {
    if (price.isFree === true) return 'Bezpłatne'

    if (price.min !== null && price.min > 0) {
        if (price.max !== null && price.max > price.min) {
            return `${price.min}–${price.max} zł`
        }
        return `${price.min} zł`
    }

    // Np. isFree = null i min = 0 – pokazujemy oryginalny tekst ze źródła
    if (price.raw !== null && price.raw.trim() !== '') return price.raw

    return 'Brak danych o cenie'
}

// ============================================================
// Odległość
// ============================================================

// Odległość w linii prostej (wzór haversine) w kilometrach
export function getDistanceKm(lat1: number, lng1: number, lat2: number, lng2: number): number {
    const toRad = (deg: number) => (deg * Math.PI) / 180
    const earthRadiusKm = 6371
    const dLat = toRad(lat2 - lat1)
    const dLng = toRad(lng2 - lng1)
    const a =
        Math.sin(dLat / 2) ** 2 +
        Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2
    return earthRadiusKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
}

export function hasCoordinates(event: Event): boolean {
    return event.venue.lat !== null && event.venue.lng !== null
}

// ============================================================
// TRYB DEMO: filtrowanie lokalne
// Odwzorowuje zachowanie GET /api/events z BACKEND_EVENTS_SPEC.md,
// żeby po podłączeniu backendu wyniki wyglądały tak samo.
// ============================================================

export function applyQueryLocally(events: Event[], query: EventQuery): Event[] {
    const from = query.from ? Date.parse(query.from) : null
    const to = query.to ? Date.parse(query.to) : null
    const hasUserPosition = query.lat !== undefined && query.lng !== undefined

    const result: Event[] = []

    for (const event of events) {
        const start = Date.parse(event.start)
        const end = event.end !== null ? Date.parse(event.end) : start

        // Wydarzenie TRWA w oknie: start < to AND coalesce(end, start) > from
        if (to !== null && !(start < to)) continue
        if (from !== null && !(end > from)) continue

        if (query.category && query.category.length > 0 && !query.category.includes(event.category)) {
            continue
        }

        // Cena
        const priceUnknown = event.price.min === null && event.price.isFree !== true
        if (query.free && event.price.isFree !== true) continue
        if (priceUnknown && query.includeUnknownPrice === false) continue
        if (query.maxPrice !== undefined && !priceUnknown) {
            const fitsBudget =
                event.price.isFree === true ||
                (event.price.min !== null && event.price.min <= query.maxPrice)
            if (!fitsBudget) continue
        }

        // null = brak informacji, więc przy filtrze „w pomieszczeniu” takie wydarzenie odpada
        if (query.indoor !== undefined && event.indoor !== query.indoor) continue
        if (query.audience && !event.audience.groups.includes(query.audience)) continue
        if (query.lang && !event.languages.includes(query.lang)) continue
        if (query.timeKnown && !event.timeKnown) continue

        // Odległość
        let distanceKm: number | undefined
        if (hasUserPosition) {
            if (event.venue.lat !== null && event.venue.lng !== null) {
                distanceKm = getDistanceKm(query.lat!, query.lng!, event.venue.lat, event.venue.lng)
            }
            if (query.radiusKm !== undefined) {
                // Wydarzenia bez współrzędnych pomijamy, gdy podano promień
                if (distanceKm === undefined || distanceKm > query.radiusKm) continue
            }
        }

        result.push(distanceKm !== undefined ? { ...event, distanceKm } : event)
    }

    result.sort((a, b) => Date.parse(a.start) - Date.parse(b.start))

    return result.slice(0, query.limit ?? 100)
}

// Kolejność na listach: najpierw wydarzenia o znanej godzinie (po starcie), potem trwające
// kilka dni / bez godziny (wystawy, cykle) – po dacie końca. Backend sortuje po starcie, więc
// wystawy zaczęte w zeszłym roku zasłaniały wszystko, co dzieje się dziś o konkretnej godzinie.
export function sortForDisplay(events: Event[]): Event[] {
    const ongoing = (event: Event) => !event.timeKnown || isMultiDay(event)
    const time = (iso: string | null) => (iso ? Date.parse(iso) : Number.POSITIVE_INFINITY)
    return [...events].sort((a, b) => {
        const byKind = Number(ongoing(a)) - Number(ongoing(b))
        if (byKind !== 0) return byKind
        if (ongoing(a)) return time(a.end) - time(b.end) || a.id.localeCompare(b.id)
        return time(a.start) - time(b.start) || a.id.localeCompare(b.id)
    })
}
