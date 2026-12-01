// Warstwa komunikacji z backendem wydarzeń.
// Komponenty NIE wołają fetch() bezpośrednio – korzystają tylko z funkcji z tego pliku.
//
// Endpointy (BACKEND_EVENTS_SPEC.md):
//   GET /api/events          – lista z filtrami
//   GET /api/events/{id}     – jedno wydarzenie
//   GET /api/events/sources  – skąd mamy dane

import { API_ENDPOINTS, USE_DEMO_DATA } from './apiConfig'
import type { Event, EventQuery, EventSourceInfo } from '../features/discover/types/event'
import { applyQueryLocally } from '../features/discover/utils/eventUtils'

// ------------------------------------------------------------
// Prawdziwe API
// ------------------------------------------------------------

// Zamienia obiekt zapytania na ?from=...&category=muzyka,sport
function buildQueryString(query: EventQuery): string {
    const params = new URLSearchParams()

    for (const [key, value] of Object.entries(query)) {
        if (value === undefined || value === null || value === '') continue

        if (Array.isArray(value)) {
            if (value.length > 0) params.set(key, value.join(','))
        } else {
            params.set(key, String(value))
        }
    }

    const text = params.toString()
    return text ? `?${text}` : ''
}

async function getJson<T>(url: string): Promise<T> {
    const response = await fetch(url, { headers: { Accept: 'application/json' } })

    if (!response.ok) {
        throw new Error(`Serwer zwrócił błąd ${response.status}`)
    }

    return (await response.json()) as T
}

// ------------------------------------------------------------
// TRYB DEMO – lokalny plik z prawdziwymi danymi GAK
// (używany, dopóki w .env.local nie ma VITE_API_URL)
// ------------------------------------------------------------

interface ImportFile {
    source: string
    fetchedAt: string
    events: Event[]
}

async function loadDemoFile(): Promise<ImportFile> {
    // Import dynamiczny: plik ładuje się dopiero, gdy jest potrzebny
    const module = await import('../features/discover/data/events_gak.json')
    return module.default as unknown as ImportFile
}

// Krótkie opóźnienie, żeby w trybie demo było widać stan ładowania jak przy prawdziwym API
function wait(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms))
}

// ------------------------------------------------------------
// Funkcje publiczne
// ------------------------------------------------------------

export async function fetchEvents(query: EventQuery): Promise<Event[]> {
    if (USE_DEMO_DATA) {
        const file = await loadDemoFile()
        await wait(350)
        return applyQueryLocally(file.events, query)
    }

    return getJson<Event[]>(API_ENDPOINTS.events + buildQueryString(query))
}

export async function fetchEventById(id: string): Promise<Event | null> {
    if (USE_DEMO_DATA) {
        const file = await loadDemoFile()
        return file.events.find((event) => event.id === id) ?? null
    }

    const response = await fetch(API_ENDPOINTS.eventById(id))
    if (response.status === 404) return null
    if (!response.ok) throw new Error(`Serwer zwrócił błąd ${response.status}`)
    return (await response.json()) as Event
}

export async function fetchEventSources(): Promise<EventSourceInfo[]> {
    if (USE_DEMO_DATA) {
        const file = await loadDemoFile()
        return [
            {
                source: file.source,
                count: file.events.length,
                lastFetchedAt: file.fetchedAt,
                lastImportedAt: null,
            },
        ]
    }

    return getJson<EventSourceInfo[]>(API_ENDPOINTS.sources)
}
