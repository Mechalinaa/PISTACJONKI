// JEDNO miejsce konfiguracji API.
//
// Adres backendu ustawiasz w pliku frontend/.env.local, np.:
//   VITE_API_URL=http://localhost:8080
//
// Jeśli VITE_API_URL nie jest ustawione, aplikacja działa w TRYBIE DEMO:
// wydarzenia czytamy z lokalnego pliku events_gak.json (prawdziwe dane ze scrapera GAK).

const apiUrlFromEnv: string | undefined = import.meta.env.VITE_API_URL

export const API_BASE_URL = (apiUrlFromEnv ?? '').replace(/\/$/, '')

export const USE_DEMO_DATA = API_BASE_URL === ''

export const API_ENDPOINTS = {
    events: `${API_BASE_URL}/api/events`,
    eventById: (id: string) => `${API_BASE_URL}/api/events/${encodeURIComponent(id)}`,
    sources: `${API_BASE_URL}/api/events/sources`,
}
