// Drobne funkcje formatujące wspólne dla modułów Profile i grupy.
import { localeTag } from '../i18n'

// Polska odmiana (używana tylko tam, gdzie tekst jest zawsze po polsku): pluralize(1, 'osoba', 'osoby', 'osób') → "osoba"
export function pluralize(count: number, one: string, few: string, many: string): string {
    if (count === 1) return one
    const lastDigit = count % 10
    const lastTwoDigits = count % 100
    if (lastDigit >= 2 && lastDigit <= 4 && !(lastTwoDigits >= 12 && lastTwoDigits <= 14)) return few
    return many
}

// "2026-12-01T10:00:00Z" → "1 grudnia 2026"
export function formatDate(iso: string): string {
    return new Intl.DateTimeFormat(localeTag(), { day: 'numeric', month: 'long', year: 'numeric' }).format(
        new Date(iso)
    )
}

// "2026-12-01T10:00:00Z" → "1 grudnia 2026, 11:00" (czas lokalny przeglądarki)
export function formatDateTime(iso: string): string {
    return new Intl.DateTimeFormat(localeTag(), {
        day: 'numeric',
        month: 'long',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
    }).format(new Date(iso))
}
