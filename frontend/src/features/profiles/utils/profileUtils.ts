import type { Profile, Relation } from '../types/profile'
import { pluralize } from '../../../utils/format'

export const RELATION_LABELS: Record<Relation, string> = {
    CHILD: 'Dziecko',
    SENIOR: 'Senior',
    PARTNER: 'Partner / partnerka',
    OTHER: 'Znajomy / inna osoba',
}

export const MAX_DEPENDENTS = 10
export const MAX_LABELS = 80
export const MAX_NOTE_LENGTH = 500
export const MAX_NAME_LENGTH = 100
export const MIN_BIRTH_YEAR = 1900

// Języki do wyboru w profilu – tylko te, które obsługuje aplikacja
// (słownik etykiet ?lang=pl|en|uk i języki wydarzeń w EVENT_SCHEMA.md).
// Kody ISO 639-1 – dokładnie tak, jak przyjmuje je backend.
export const PROFILE_LANGUAGES: Record<string, string> = {
    pl: 'Polski',
    en: 'Angielski',
    uk: 'Ukraiński',
}

export function getLanguageName(code: string): string {
    return PROFILE_LANGUAGES[code] ?? code.toUpperCase()
}

export function describeAge(age: number | null): string {
    if (age === null) return 'Wiek: nie podano'
    return `${age} ${pluralize(age, 'rok', 'lata', 'lat')}`
}

export function describeProfileKind(profile: Pick<Profile, 'kind' | 'relation'>): string {
    if (profile.kind === 'SELF') return 'Twój profil'
    return profile.relation ? `Podopieczny · ${RELATION_LABELS[profile.relation]}` : 'Podopieczny'
}
