// Proste adresy stron aplikacji (bez zewnętrznej biblioteki routingu).
// Dzięki nim działa przycisk „Wstecz”, wejście z adresu i powrót po zalogowaniu.

import { parseJoinPath, savePendingJoinCode } from './features/groups/utils/inviteCode'

export type PageName =
    | 'Odkrywaj'
    | 'Mój plan'
    | 'Zapisane'
    | 'Profile i grupy'
    | 'Ustawienia'
    | 'Moje konto' // poza głównym menu – otwierana kartą użytkownika w Sidebarze
    | 'Logowanie'

export type AuthMode = 'login' | 'register'

export interface Route {
    page: PageName
    authMode: AuthMode // tylko dla strony „Logowanie”
    returnTo: PageName | null // dokąd wrócić po zalogowaniu
}

const PATHS: Record<PageName, string> = {
    Odkrywaj: '/',
    'Mój plan': '/moj-plan',
    Zapisane: '/zapisane',
    'Profile i grupy': '/profile-i-grupy',
    Ustawienia: '/ustawienia',
    'Moje konto': '/konto',
    Logowanie: '/logowanie',
}

const REGISTER_PATH = '/rejestracja'

// Strony dostępne tylko po zalogowaniu. Gość korzysta wyłącznie z Odkrywaj.
export const PROTECTED_PAGES: PageName[] = ['Mój plan', 'Zapisane', 'Profile i grupy', 'Ustawienia', 'Moje konto']

export function isProtected(page: PageName): boolean {
    return PROTECTED_PAGES.includes(page)
}

export function pathOf(page: PageName, authMode: AuthMode = 'login'): string {
    if (page === 'Logowanie' && authMode === 'register') return REGISTER_PATH
    return PATHS[page]
}

// Adres → strona. Nieznany adres prowadzi do Odkrywaj.
export function parseRoute(pathname: string): Route {
    const path = pathname.replace(/\/+$/, '') || '/'
    if (path === REGISTER_PATH) return { page: 'Logowanie', authMode: 'register', returnTo: null }

    const page = (Object.keys(PATHS) as PageName[]).find((name) => PATHS[name] === path)
    return { page: page ?? 'Odkrywaj', authMode: 'login', returnTo: null }
}

// Pierwsza strona po uruchomieniu. Link zaproszenia /join/KOD zapamiętuje kod
// i prowadzi do „Profile i grupy” (gość zobaczy najpierw logowanie).
export function getInitialRoute(): Route {
    const joinCode = parseJoinPath(window.location.pathname)
    if (joinCode) {
        savePendingJoinCode(joinCode)
        return { page: 'Profile i grupy', authMode: 'login', returnTo: null }
    }
    return parseRoute(window.location.pathname)
}
