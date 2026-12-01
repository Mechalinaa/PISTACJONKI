// Kody zaproszeń (PROFILES_API.md, „Zaproszenia”):
// 8 znaków z alfabetu bez mylących znaków 0/O/1/I/L, ważne 7 dni.
// Wielkość liter, spacje i myślniki nie mają znaczenia.

export const INVITE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'
export const INVITE_CODE_LENGTH = 8

// "abcd-efgh " → "ABCDEFGH"
export function normalizeInviteCode(input: string): string {
    return input.toUpperCase().replace(/[\s-]/g, '')
}

export function isValidInviteCode(code: string): boolean {
    return (
        code.length === INVITE_CODE_LENGTH && [...code].every((char) => INVITE_ALPHABET.includes(char))
    )
}

// "ABCDEFGH" → "ABCD-EFGH" (łatwiej przeczytać i podyktować)
export function formatInviteCode(code: string): string {
    return code.length === 8 ? `${code.slice(0, 4)}-${code.slice(4)}` : code
}

// Link, który można wysłać znajomym
export function buildInviteLink(code: string): string {
    return `${window.location.origin}/join/${code}`
}

// ---------- Link /join/KOD ----------

// Zwraca kod z adresu /join/KOD albo null
export function parseJoinPath(pathname: string): string | null {
    const match = /^\/join\/([^/?#]+)\/?$/.exec(pathname)
    return match ? normalizeInviteCode(decodeURIComponent(match[1])) : null
}

// Kod czeka w sessionStorage, aż użytkownik się zaloguje
const PENDING_KEY = 'smartapp.pendingJoinCode'

export function savePendingJoinCode(code: string) {
    sessionStorage.setItem(PENDING_KEY, code)
}

export function readPendingJoinCode(): string | null {
    return sessionStorage.getItem(PENDING_KEY)
}

export function clearPendingJoinCode() {
    sessionStorage.removeItem(PENDING_KEY)
}
