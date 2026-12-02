// Wspólny klient API dla endpointów kont, profili i grup.
//
// - dokleja nagłówek Authorization: Bearer <token> do endpointów wymagających logowania,
// - zamienia odpowiedź błędu (ProblemDetail, RFC 9457) na ApiError z polem `code`,
// - przy 401 na endpoincie z tokenem: woła handler, który usuwa token i wylogowuje,
// - dokleja Accept-Language (pl/en) – backend zwraca treści w języku interfejsu.
//
// Endpointy publiczne (wydarzenia, słownik etykiet, logowanie) wołamy BEZ tokenu,
// dlatego nieważny token nigdy nie blokuje ich działania.

import { apiUrl } from './apiConfig'
import { languageHeaders } from '../i18n'

// Format błędu z backendu
export interface ProblemDetail {
    type?: string
    title?: string
    status: number
    detail?: string
    code?: string
    errors?: string[] // błędy walidacji: ["pole: komunikat", ...]
    invalidLabels?: string[] // przy UNKNOWN_LABELS
}

// Kody, których nie wysyła backend, ale nadajemy je sami
export const NETWORK_ERROR = 'NETWORK_ERROR' // brak połączenia z backendem
export const UNKNOWN_ERROR = 'UNKNOWN_ERROR'
export const VALIDATION_ERROR = 'VALIDATION_ERROR' // 400 z listą `errors`

export class ApiError extends Error {
    status: number
    code: string
    fieldErrors: string[]
    invalidLabels: string[]

    constructor(status: number, code: string, problem?: ProblemDetail) {
        super(code)
        this.name = 'ApiError'
        this.status = status
        this.code = code
        this.fieldErrors = problem?.errors ?? []
        this.invalidLabels = problem?.invalidLabels ?? []
    }
}

// Zamienia dowolny błąd na ApiError (przydatne w blokach catch)
export function toApiError(error: unknown): ApiError {
    if (error instanceof ApiError) return error
    return new ApiError(0, UNKNOWN_ERROR)
}

// ---------- Token i reakcja na 401 ----------

let currentToken: string | null = null
let onUnauthorized: (() => void) | null = null

// Ustawia AuthProvider – klient API sam nie wie nic o stanie logowania
export function setApiToken(token: string | null) {
    currentToken = token
}

// Aktualny token (np. do signed URL agenta, który wołamy poza apiRequest). null = gość.
export function getApiToken(): string | null {
    return currentToken
}

export function setUnauthorizedHandler(handler: (() => void) | null) {
    onUnauthorized = handler
}

// ---------- Wysyłanie żądań ----------

type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

interface RequestOptions {
    method?: HttpMethod
    body?: unknown
    auth?: boolean // true = endpoint 🔒 (wymaga tokenu)
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
    const { method = 'GET', body, auth = false } = options

    const headers: Record<string, string> = { Accept: 'application/json', ...languageHeaders() }
    if (body !== undefined) headers['Content-Type'] = 'application/json'

    if (auth) {
        if (!currentToken) {
            // Bez tokenu nie ma sensu pytać backendu – wynik byłby i tak 401
            onUnauthorized?.()
            throw new ApiError(401, 'UNAUTHORIZED')
        }
        headers.Authorization = `Bearer ${currentToken}`
    }

    let response: Response
    try {
        response = await fetch(apiUrl(path), {
            method,
            headers,
            body: body !== undefined ? JSON.stringify(body) : undefined,
        })
    } catch {
        // fetch rzuca wyjątek tylko przy problemie z siecią / CORS / wyłączonym serwerem
        throw new ApiError(0, NETWORK_ERROR)
    }

    if (response.ok) {
        if (response.status === 204) return undefined as T
        const text = await response.text()
        return (text ? JSON.parse(text) : undefined) as T
    }

    const problem = await readProblem(response)
    const code = problem?.code ?? (problem?.errors ? VALIDATION_ERROR : statusToCode(response.status))

    if (response.status === 401 && auth) {
        onUnauthorized?.()
    }

    throw new ApiError(response.status, code, problem)
}

async function readProblem(response: Response): Promise<ProblemDetail | undefined> {
    try {
        return (await response.json()) as ProblemDetail
    } catch {
        return undefined
    }
}

// Gdy backend nie podał `code` – wyznaczamy go ze statusu HTTP
function statusToCode(status: number): string {
    if (status === 401) return 'UNAUTHORIZED'
    if (status === 403) return 'FORBIDDEN'
    if (status === 404) return 'NOT_FOUND'
    if (status === 409) return 'CONFLICT'
    return UNKNOWN_ERROR
}
