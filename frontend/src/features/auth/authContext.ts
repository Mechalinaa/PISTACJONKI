import { createContext } from 'react'

import type { Me } from '../profiles/types/profile'
import type { RegisterInput } from './authService'

// loading = sprawdzamy zapisany token, error = brak połączenia przy sprawdzaniu
export type AuthStatus = 'loading' | 'anonymous' | 'authenticated' | 'error'

export interface AuthContextValue {
    status: AuthStatus
    me: Me | null
    // Komunikat pokazywany na ekranie logowania, np. „Sesja wygasła”
    notice: string | null
    login: (email: string, password: string) => Promise<void>
    register: (input: RegisterInput) => Promise<void>
    loginWithGoogle: (idToken: string) => Promise<void>
    logout: () => void
    // Odświeża dane konta (GET /api/me), np. po zmianie zgody
    refreshMe: () => Promise<void>
    retry: () => void
}

export const AuthContext = createContext<AuthContextValue | null>(null)
