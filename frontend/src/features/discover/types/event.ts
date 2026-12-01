// Model wydarzenia – zgodny z EVENT_SCHEMA.md (wersja v3).
// ZASADA: null = „źródło nie podaje”. Nigdy nie zamieniamy null na false / 0 / "".

export type EventCategory =
    | 'muzyka'
    | 'teatr'
    | 'film'
    | 'wystawa'
    | 'warsztaty'
    | 'sport'
    | 'spacer'
    | 'spotkanie'
    | 'nauka'
    | 'taniec'
    | 'literatura'
    | 'inne'

// Znormalizowane grupy odbiorców (audience.groups)
export type AudienceGroup =
    | 'dzieci'
    | 'mlodziez'
    | 'dorosli'
    | 'seniorzy'
    | 'rodziny'
    | 'gluchi'

export interface EventVenue {
    name: string
    address: string | null
    district: string | null
    lat: number | null
    lng: number | null
}

export interface EventPrice {
    min: number | null
    max: number | null
    currency: string
    isFree: boolean | null
    raw: string | null
}

export interface EventAudience {
    ageMin: number | null
    familyFriendly: boolean | null
    seniorFriendly: boolean | null
    groups: string[]
}

export interface EventAccessibility {
    wheelchair: boolean | null
    elevator: boolean | null
    accessibleToilet: boolean | null
    inductionLoop: boolean | null
    stepFree: boolean | null
    signLanguage: boolean | null
    raw: string | null
}

export interface Event {
    id: string
    title: string
    description: string | null
    category: string
    tags: string[]
    start: string // ISO 8601 z offsetem
    end: string | null
    venue: EventVenue
    price: EventPrice
    indoor: boolean | null
    audience: EventAudience
    languages: string[] // ISO 639-1, [] = źródło nie podaje
    accessibility: EventAccessibility
    registrationRequired: boolean | null
    source: {
        name: string
        url: string
    }
    url: string // link do konkretnego wydarzenia
    fetchedAt: string
    timeKnown: boolean // false = znamy tylko datę, godziny 00:00 NIE pokazujemy
    seriesId: string | null
    raw: {
        dateText: string | null
        timeText: string | null
    }
    sourceCategory: string | null
    organizer: string | null
    imageUrl: string | null
    isOnline: boolean | null
    bookingUrl: string | null

    // Pola wyników GET /api/events (docs/EVENTS_API.md) – zależą od zapytania, nie od wydarzenia.
    // distanceKm: null = nie podano punktu albo wydarzenie nie ma współrzędnych.
    // W trybie demo (plik lokalny) pola mogą nie występować.
    distanceKm?: number | null
    // fallback: true = w wybranym terminie nic nie było – to wydarzenia z najbliższego dnia
    fallback?: boolean
}

// Parametry GET /api/events (BACKEND_EVENTS_SPEC.md, sekcja 3)
export interface EventQuery {
    from?: string
    to?: string
    category?: string[]
    maxPrice?: number
    free?: boolean
    includeUnknownPrice?: boolean
    lat?: number
    lng?: number
    radiusKm?: number
    indoor?: boolean
    audience?: string
    lang?: string
    timeKnown?: boolean
    limit?: number
}

// Odpowiedź GET /api/events/sources
export interface EventSourceInfo {
    source: string
    name?: string | null // nazwa instytucji, np. „Trojmiasto.pl” (z backendu)
    upcomingCount?: number // wydarzenia, które jeszcze się nie skończyły (z backendu)
    count: number
    lastFetchedAt: string
    lastImportedAt: string | null
}

// ----- Typy używane tylko przez moduł Odkrywaj -----

// Pozycja listy „Dla kogo szukamy?” (bez szczegółów – te pobieramy po wyborze)
export interface SearchProfileOption {
    id: string
    type: 'profile' | 'dependent' | 'group'
    label: string
}

export type SearchMode = 'match' | 'all'

export type ViewMode = 'list' | 'map'

// Wartości z formularza „Zaplanuj swój dzień”
export interface SearchFormValues {
    profileId: string
    startLocation: string
    date: string // RRRR-MM-DD
    startTime: string // GG:MM
    endTime: string // GG:MM
}

// Dodatkowe filtry z panelu „Filtry”
// Filtry z panelu „Filtry” – tylko te, które mają pokrycie w danych scraperów
// (bez „pod dachem” i „język”: indoor/languages są prawie zawsze puste – patrz raport z audytu).
export interface ExtraFilters {
    freeOnly: boolean
    includeUnknownPrice: boolean
    audience: string // '' = dowolna
    timeKnownOnly: boolean
    radiusKm: number | null // null = bez limitu
}

export interface UserCoordinates {
    lat: number
    lng: number
}
