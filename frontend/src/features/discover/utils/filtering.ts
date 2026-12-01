// Filtry liczone po stronie przeglądarki na pełnym zbiorze z GET /api/events:
// budżet (z dynamicznym zakresem suwaka) i promień odległości.
//
// Dlaczego nie parametry maxPrice / radiusKm w zapytaniu: maksimum suwaka musi pochodzić
// z wydarzeń spełniających WSZYSTKIE pozostałe kryteria, ale BEZ budżetu – inaczej budżet
// ograniczałby sam siebie. Jedno zapytanie bez budżetu i promienia daje oba zbiory naraz.
// Reguły są takie same jak w backendzie (EventSpecifications.withinBudget / withinRadius).

import type { Event, UserCoordinates } from '../types/event'

// ---------- Cena ----------

// Nieznana cena: brak kwoty i brak potwierdzenia „bezpłatne”. NIE traktujemy jej jak 0 zł.
export function isPriceUnknown(event: Event): boolean {
    return event.price.min === null && event.price.isFree !== true
}

// Najwyższa znana cena wydarzenia: górna granica przedziału, a bez niej pojedyncza cena
function highestPrice(event: Event): number | null {
    if (event.price.isFree === true && event.price.min === null && event.price.max === null) return 0
    return event.price.max ?? event.price.min
}

// Maksimum suwaka: najwyższa znana cena wśród wydarzeń (null = żadne nie ma znanej ceny)
export function highestKnownPrice(events: Event[]): number | null {
    let highest: number | null = null
    for (const event of events) {
        const price = highestPrice(event)
        if (price !== null && (highest === null || price > highest)) highest = price
    }
    return highest === null ? null : Math.ceil(highest)
}

// Mieści się w budżecie (na osobę): najtańszy bilet price.min <= budżet albo potwierdzone
// bezpłatne. Nieznana cena tylko wtedy, gdy użytkownik ją dopuszcza.
export function fitsBudget(event: Event, budget: number, includeUnknownPrice: boolean): boolean {
    if (event.price.isFree === true) return true
    if (event.price.min === null) return includeUnknownPrice
    return event.price.min <= budget
}

// ---------- Odległość ----------

const EARTH_RADIUS_KM = 6371
const DEG_TO_RAD = Math.PI / 180

// Ta sama formuła co backend (GeoDistance.km): sferyczne prawo cosinusów, wynik do 0,01 km
export function distanceKm(from: UserCoordinates, lat: number, lng: number): number {
    const phi1 = from.lat * DEG_TO_RAD
    const phi2 = lat * DEG_TO_RAD
    const cosAngle =
        Math.sin(phi1) * Math.sin(phi2) + Math.cos(phi1) * Math.cos(phi2) * Math.cos((lng - from.lng) * DEG_TO_RAD)
    const angle = Math.acos(Math.max(-1, Math.min(1, cosAngle)))
    return Math.round(EARTH_RADIUS_KM * angle * 100) / 100
}

// Odległość wydarzenia od punktu startu: z odpowiedzi API (distanceKm), a w trybie offline
// liczona lokalnie. null = wydarzenie nie ma współrzędnych – nie wymyślamy odległości.
export function eventDistance(event: Event, origin: UserCoordinates): number | null {
    if (typeof event.distanceKm === 'number') return event.distanceKm
    if (event.venue.lat === null || event.venue.lng === null) return null
    return distanceKm(origin, event.venue.lat, event.venue.lng)
}

export interface RadiusResult {
    events: Event[]
    withoutCoordinates: number // pominięte, bo źródło nie podaje lokalizacji
    outsideRadius: number
}

export function filterByRadius(events: Event[], origin: UserCoordinates, radiusKm: number): RadiusResult {
    const kept: Event[] = []
    let withoutCoordinates = 0
    let outsideRadius = 0
    for (const event of events) {
        const distance = eventDistance(event, origin)
        if (distance === null) withoutCoordinates++
        else if (distance > radiusKm) outsideRadius++
        else kept.push(event)
    }
    return { events: kept, withoutCoordinates, outsideRadius }
}
