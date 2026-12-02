// Proste adresy stron aplikacji (bez zewnętrznej biblioteki routingu).
// Dzięki nim działa przycisk „Wstecz”, wejście z adresu i powrót po zalogowaniu.

import { parseJoinPath, savePendingJoinCode } from './features/groups/utils/inviteCode'

export type PageName =
    // Menu główne po zalogowaniu (Sidebar)
    | 'Odkrywaj'
    | 'Zaplanuj'
    | 'Plan B'
    | 'Preferencje'
    | 'Mapa'
    | 'Grupy'
    | 'Mój dzień'
    // Widok wyszukiwania (publiczny, poza menu – otwierany ze strony głównej)
    | 'Szukaj'
    // Ukryte w menu, ale nadal dostępne pod swoim adresem
    | 'Mój plan'
    | 'Zapisane'
    | 'Ustawienia'
    | 'Moje konto'
    | 'Logowanie'

export type AuthMode = 'login' | 'register'

// Identyfikator strony → klucz tłumaczenia jej nazwy (pages.* w i18n/locales). Identyfikatory zostają
// polskie (to logika routingu i adresy), na ekranie pokazujemy t(pageLabelKey(page)).
const PAGE_KEYS: Record<PageName, string> = {
    Odkrywaj: 'discover',
    Zaplanuj: 'plan',
    'Plan B': 'planB',
    Preferencje: 'preferences',
    Mapa: 'map',
    Grupy: 'groups',
    'Mój dzień': 'myDay',
    Szukaj: 'search',
    'Mój plan': 'myPlan',
    Zapisane: 'saved',
    Ustawienia: 'settings',
    'Moje konto': 'account',
    Logowanie: 'login',
}

export function pageLabelKey(page: PageName): string {
    return `pages.${PAGE_KEYS[page]}`
}

export interface Route {
    page: PageName
    authMode: AuthMode // tylko dla strony „Logowanie”
    returnTo: PageName | null // dokąd wrócić po zalogowaniu
}

const PATHS: Record<PageName, string> = {
    Odkrywaj: '/',
    Zaplanuj: '/zaplanuj',
    'Mój dzień': '/moj-dzien',
    'Plan B': '/plan-b',
    Preferencje: '/preferencje',
    Mapa: '/mapa',
    Grupy: '/grupy',
    Szukaj: '/szukaj',
    'Mój plan': '/moj-plan',
    Zapisane: '/zapisane',
    Ustawienia: '/ustawienia',
    'Moje konto': '/konto',
    Logowanie: '/logowanie',
}

const REGISTER_PATH = '/rejestracja'

// Dawne adresy, które nadal mają działać (np. zapisane zakładki w przeglądarce)
const LEGACY_PATHS: Record<string, PageName> = {
    '/profile-i-grupy': 'Grupy',
}

// Strony dostępne tylko po zalogowaniu. Gość ma stronę główną, Szukaj wydarzeń, agenta
// i Mapę (uproszczony widok – GuestMapPage).
export const PROTECTED_PAGES: PageName[] = [
    'Zaplanuj',
    'Mój dzień',
    'Plan B',
    'Preferencje',
    'Grupy',
    'Mój plan',
    'Zapisane',
    'Ustawienia',
    'Moje konto',
]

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

    const page = (Object.keys(PATHS) as PageName[]).find((name) => PATHS[name] === path) ?? LEGACY_PATHS[path]
    return { page: page ?? 'Odkrywaj', authMode: 'login', returnTo: null }
}

// Pierwsza strona po uruchomieniu. Link zaproszenia /join/KOD zapamiętuje kod
// i prowadzi do „Grupy” (gość zobaczy najpierw logowanie).
export function getInitialRoute(): Route {
    const joinCode = parseJoinPath(window.location.pathname)
    if (joinCode) {
        savePendingJoinCode(joinCode)
        return { page: 'Grupy', authMode: 'login', returnTo: null }
    }
    return parseRoute(window.location.pathname)
}
