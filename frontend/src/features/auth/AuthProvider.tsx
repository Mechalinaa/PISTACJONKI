import { useCallback, useEffect, useState } from 'react'
import type { ReactNode } from 'react'

import { IS_BACKEND_CONFIGURED } from '../../services/apiConfig'
import { setApiToken, setUnauthorizedHandler, toApiError } from '../../services/apiClient'
import { fetchMe } from '../profiles/services/profilesService'
import type { Me } from '../profiles/types/profile'
import { AuthContext } from './authContext'
import type { AuthStatus } from './authContext'
import * as authService from './authService'
import type { AuthResponse, RegisterInput, StoredSession } from './authService'

// Odczyt zapisanego tokenu przy starcie aplikacji
function loadInitialSession(): StoredSession | null {
    if (!IS_BACKEND_CONFIGURED) return null
    const session = authService.readSession()
    setApiToken(session?.token ?? null)
    return session
}

// Trzyma stan logowania dla całej aplikacji.
// Aplikacja działa także bez logowania – konto jest dodatkiem (Odkrywaj jest publiczny).
function AuthProvider({ children }: { children: ReactNode }) {
    const [session, setSession] = useState<StoredSession | null>(loadInitialSession)
    const [me, setMe] = useState<Me | null>(null)
    const [status, setStatus] = useState<AuthStatus>(session ? 'loading' : 'anonymous')
    const [notice, setNotice] = useState<string | null>(null)
    const [checkCounter, setCheckCounter] = useState(0)

    // Wylogowanie lokalne (backend nie ma sesji – wystarczy usunąć token)
    const endSession = useCallback((message: string | null) => {
        authService.clearSession()
        setApiToken(null)
        setSession(null)
        setMe(null)
        setStatus('anonymous')
        setNotice(message)
    }, [])

    // 401 z dowolnego endpointu 🔒 → usuń token i pokaż logowanie
    useEffect(() => {
        setUnauthorizedHandler(() => endSession('Sesja wygasła. Zaloguj się ponownie.'))
        return () => setUnauthorizedHandler(null)
    }, [endSession])

    // Sprawdzenie zapisanego tokenu: GET /api/me
    useEffect(() => {
        if (status !== 'loading') return
        let cancelled = false

        fetchMe()
            .then((account) => {
                if (cancelled) return
                setMe(account)
                setStatus('authenticated')
            })
            .catch((error: unknown) => {
                if (cancelled) return
                // 401 obsłużył już handler powyżej; inne błędy = brak połączenia
                if (toApiError(error).status !== 401) setStatus('error')
            })

        return () => {
            cancelled = true
        }
    }, [status, checkCounter])

    // Token jest ważny 24 h – po tym czasie wylogowujemy automatycznie
    useEffect(() => {
        if (!session) return
        const msLeft = Date.parse(session.expiresAt) - Date.now()
        const timer = setTimeout(
            () => endSession('Sesja wygasła po 24 godzinach. Zaloguj się ponownie.'),
            Math.max(msLeft, 0)
        )
        return () => clearTimeout(timer)
    }, [session, endSession])

    // Wspólne dla rejestracji, logowania i Google
    const applyAuthResponse = (response: AuthResponse) => {
        const newSession = { token: response.token, expiresAt: response.expiresAt }
        authService.saveSession(newSession)
        setApiToken(response.token)
        setSession(newSession)
        setMe(response.me)
        setStatus('authenticated')
        setNotice(null)
    }

    const value = {
        status,
        me,
        notice,
        login: async (email: string, password: string) => {
            applyAuthResponse(await authService.login(email, password))
        },
        register: async (input: RegisterInput) => {
            applyAuthResponse(await authService.register(input))
        },
        loginWithGoogle: async (idToken: string) => {
            applyAuthResponse(await authService.loginWithGoogle(idToken))
        },
        logout: () => endSession(null),
        refreshMe: async () => {
            setMe(await fetchMe())
        },
        retry: () => {
            setStatus('loading')
            setCheckCounter((count) => count + 1)
        },
    }

    return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export default AuthProvider
