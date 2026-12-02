// Warstwa komunikacji z backendem wydarzeń.
// Komponenty NIE wołają fetch() bezpośrednio – korzystają tylko z funkcji z tego pliku.
//
// Endpointy (BACKEND_EVENTS_SPEC.md):
//   GET /api/events          – lista z filtrami
//   GET /api/events/{id}     – jedno wydarzenie
//   GET /api/events/sources  – skąd mamy dane

import { API_BASE_URL, API_ENDPOINTS, USE_DEMO_DATA } from './apiConfig'
import type { Event, EventQuery, EventSourceInfo } from '../features/discover/types/event'
import { applyQueryLocally, sortForDisplay } from '../features/discover/utils/eventUtils'
import { languageHeaders, t } from '../i18n'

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
    // Accept-Language: opisy wydarzeń w języku interfejsu (nazwy własne zostają w oryginale)
    const response = await fetch(url, { headers: { Accept: 'application/json', ...languageHeaders() } })

    if (!response.ok) {
        throw new Error(t('events.serverError', { status: response.status }))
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

// Dlaczego pokazujemy dane demo zamiast danych z backendu:
//  - 'unreachable' = serwer nie odpowiada (wyłączony, zły adres, brak sieci),
//  - 'cors'        = serwer odpowiada, ale przeglądarka zablokowała odpowiedź (CORS),
//                    np. adres strony nie jest na liście app.cors.allowed-origins backendu.
export type OfflineReason = 'unreachable' | 'cors'

// Wynik wyszukiwania. offlineDemo = nie udało się pobrać danych z backendu, pokazujemy dane demo z pliku.
export interface EventsResult {
    events: Event[]
    offlineDemo: boolean
    offlineReason: OfflineReason | null
}

async function searchDemoFile(query: EventQuery): Promise<Event[]> {
    const file = await loadDemoFile()
    await wait(350)
    return applyQueryLocally(file.events, query)
}

// fetch() rzuca TypeError tylko przy braku połączenia (serwer wyłączony, brak sieci, CORS).
// Błędy HTTP (4xx/5xx) NIE przełączają na demo – to prawdziwe błędy, które pokazujemy.
function isNetworkError(error: unknown): boolean {
    return error instanceof TypeError
}

// Przeglądarka nie mówi, czy TypeError to wyłączony serwer, czy blokada CORS.
// Diagnoza (tylko PO błędzie): żądanie w trybie no-cors nie podlega CORS – jeśli serwer na nie
// odpowie, serwer działa i problemem jest CORS; jeśli nie odpowie, serwer jest nieosiągalny.
async function diagnoseNetworkError(): Promise<OfflineReason> {
    try {
        await fetch(API_ENDPOINTS.sources, { mode: 'no-cors', cache: 'no-store', headers: languageHeaders() })
        return 'cors'
    } catch {
        return 'unreachable'
    }
}

// Szczegóły dla programisty w konsoli przeglądarki (bez danych użytkownika)
function warnAboutDemoFallback(reason: OfflineReason) {
    const page = window.location.origin
    if (reason === 'cors') {
        console.warn(
            `[Odkrywaj] Serwer ${API_BASE_URL} odpowiada, ale przeglądarka zablokowała odpowiedź (CORS) ` +
                `dla strony ${page}. Dodaj ${page} do app.cors.allowed-origins w backendzie. Pokazujemy dane demo.`
        )
    } else {
        console.warn(
            `[Odkrywaj] Brak połączenia z serwerem ${API_BASE_URL} (wyłączony, zły adres w VITE_API_URL ` +
                `albo brak sieci). Pokazujemy dane demo.`
        )
    }
}

export async function fetchEvents(query: EventQuery): Promise<EventsResult> {
    if (USE_DEMO_DATA) {
        return { events: await searchDemoFile(query), offlineDemo: false, offlineReason: null }
    }

    try {
        const events = await getJson<Event[]>(API_ENDPOINTS.events + buildQueryString(query))
        return { events: sortForDisplay(events), offlineDemo: false, offlineReason: null }
    } catch (error) {
        // Brak połączenia z backendem nie może zablokować Odkrywaj – przechodzimy na dane demo,
        // ale ustalamy, czy serwer jest wyłączony, czy blokuje nas CORS
        if (isNetworkError(error)) {
            const offlineReason = await diagnoseNetworkError()
            warnAboutDemoFallback(offlineReason)
            return { events: await searchDemoFile(query), offlineDemo: true, offlineReason }
        }
        throw error
    }
}

export async function fetchEventById(id: string): Promise<Event | null> {
    if (USE_DEMO_DATA) {
        const file = await loadDemoFile()
        return file.events.find((event) => event.id === id) ?? null
    }

    const response = await fetch(API_ENDPOINTS.eventById(id), {
        headers: { Accept: 'application/json', ...languageHeaders() },
    })
    if (response.status === 404) return null
    if (!response.ok) throw new Error(t('events.serverError', { status: response.status }))
    return (await response.json()) as Event
}

async function demoSources(): Promise<EventSourceInfo[]> {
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

export async function fetchEventSources(): Promise<EventSourceInfo[]> {
    if (USE_DEMO_DATA) return demoSources()

    try {
        return await getJson<EventSourceInfo[]>(API_ENDPOINTS.sources)
    } catch (error) {
        if (isNetworkError(error)) return demoSources()
        throw error
    }
}
