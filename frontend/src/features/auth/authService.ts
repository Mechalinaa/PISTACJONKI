// Logowanie i rejestracja (PROFILES_API.md, sekcja 2) oraz przechowywanie tokenu.

import { apiRequest } from '../../services/apiClient'
import type { Me } from '../profiles/types/profile'

export interface AuthResponse {
    token: string
    tokenType: 'Bearer'
    expiresAt: string // token ważny 24 h, brak refresh tokenów
    me: Me
}

export interface RegisterInput {
    email: string
    password: string
    displayName: string
}

// Endpointy logowania są publiczne – wysyłamy je bez tokenu

export function register(input: RegisterInput): Promise<AuthResponse> {
    return apiRequest<AuthResponse>('/api/auth/register', { method: 'POST', body: input })
}

export function login(email: string, password: string): Promise<AuthResponse> {
    return apiRequest<AuthResponse>('/api/auth/login', { method: 'POST', body: { email, password } })
}

export function loginWithGoogle(idToken: string): Promise<AuthResponse> {
    return apiRequest<AuthResponse>('/api/auth/google', { method: 'POST', body: { idToken } })
}

// ---------- Token w przeglądarce ----------
// Trzymamy tylko token i datę wygaśnięcia. Nigdy nie wypisujemy go do konsoli.

const STORAGE_KEY = 'smartapp.auth'

export interface StoredSession {
    token: string
    expiresAt: string
}

export function readSession(): StoredSession | null {
    try {
        const text = localStorage.getItem(STORAGE_KEY)
        if (!text) return null
        const session = JSON.parse(text) as StoredSession
        if (typeof session.token !== 'string' || typeof session.expiresAt !== 'string') return null
        // Wygasły token od razu usuwamy
        if (Date.parse(session.expiresAt) <= Date.now()) {
            clearSession()
            return null
        }
        return session
    } catch {
        return null
    }
}

export function saveSession(session: StoredSession) {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(session))
}

export function clearSession() {
    localStorage.removeItem(STORAGE_KEY)
}
