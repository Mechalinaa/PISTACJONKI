// JEDNO miejsce konfiguracji API.
//
// Adres backendu ustawiasz w pliku frontend/.env.local, np.:
//   VITE_API_URL=http://localhost:8080
//
// Jeśli VITE_API_URL nie jest ustawione:
//  - moduł Odkrywaj działa w TRYBIE DEMO (lokalny plik events_gak.json),
//  - moduł Profile i grupy pokazuje informację, że wymaga backendu (nie ma danych demo).

const apiUrlFromEnv: string | undefined = import.meta.env.VITE_API_URL

export const API_BASE_URL = (apiUrlFromEnv ?? '').replace(/\/$/, '')

export const USE_DEMO_DATA = API_BASE_URL === ''

// true = backend jest skonfigurowany (konta, profile i grupy mogą działać)
export const IS_BACKEND_CONFIGURED = !USE_DEMO_DATA

// Pełny adres endpointu, np. apiUrl('/api/me')
export function apiUrl(path: string): string {
    return `${API_BASE_URL}${path}`
}

export const API_ENDPOINTS = {
    events: apiUrl('/api/events'),
    eventById: (id: string) => apiUrl(`/api/events/${encodeURIComponent(id)}`),
    sources: apiUrl('/api/events/sources'),
}

// Client ID z Google Cloud Console (ten sam co GOOGLE_CLIENT_ID w backend/.env).
// Puste = przycisk „Zaloguj przez Google” nie jest pokazywany.
export const GOOGLE_CLIENT_ID: string = import.meta.env.VITE_GOOGLE_CLIENT_ID ?? ''
