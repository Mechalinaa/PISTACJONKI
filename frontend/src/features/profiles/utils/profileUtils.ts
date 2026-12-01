import type { Label, LabelType, Profile, Relation } from '../types/profile'
import { formatMoney, pluralize } from '../../../utils/format'

export const RELATION_LABELS: Record<Relation, string> = {
    CHILD: 'Dziecko',
    SENIOR: 'Senior',
    PARTNER: 'Partner / partnerka',
    OTHER: 'Inna osoba',
}

export const MAX_DEPENDENTS = 10
export const MAX_LABELS = 80
export const MAX_LANGUAGES = 10
export const MAX_NOTE_LENGTH = 500
export const MAX_NAME_LENGTH = 100
export const MIN_BIRTH_YEAR = 1900

// Najczęstsze języki do szybkiego wyboru (kody ISO 639-1). Inne można dopisać ręcznie.
export const COMMON_LANGUAGES: Record<string, string> = {
    pl: 'Polski',
    en: 'Angielski',
    uk: 'Ukraiński',
    de: 'Niemiecki',
    ru: 'Rosyjski',
    fr: 'Francuski',
    es: 'Hiszpański',
    it: 'Włoski',
    cs: 'Czeski',
    lt: 'Litewski',
    be: 'Białoruski',
    sv: 'Szwedzki',
}

export function getLanguageName(code: string): string {
    return COMMON_LANGUAGES[code] ?? code.toUpperCase()
}

// Rozdziela kody etykiet profilu według typu ze słownika (kody spoza słownika pomija)
export function splitLabelsByType(codes: string[], byCode: Map<string, Label>): Record<LabelType, Label[]> {
    const result: Record<LabelType, Label[]> = { INTEREST: [], NEED: [], PREFERENCE: [] }
    for (const code of codes) {
        const label = byCode.get(code)
        if (label) result[label.type].push(label)
    }
    return result
}

export function describeAge(age: number | null): string {
    if (age === null) return 'Wiek: nie podano'
    return `${age} ${pluralize(age, 'rok', 'lata', 'lat')}`
}

// null = nie podano (to NIE jest 0 zł)
export function describeBudget(maxBudget: number | null): string {
    if (maxBudget === null) return 'Budżet: nie podano'
    if (maxBudget === 0) return 'Tylko bezpłatne (0 zł)'
    return `Do ${formatMoney(maxBudget)} na osobę`
}

export function describeProfileKind(profile: Pick<Profile, 'kind' | 'relation'>): string {
    if (profile.kind === 'SELF') return 'Profil własny'
    return profile.relation ? `Podopieczny · ${RELATION_LABELS[profile.relation]}` : 'Podopieczny'
}
