import type { Profile, Relation } from '../types/profile'
import { t } from '../../../i18n'

export const RELATIONS: Relation[] = ['CHILD', 'SENIOR', 'PARTNER', 'OTHER']

// Nazwa relacji w języku interfejsu (profiles.relations.*)
export function relationLabel(relation: Relation): string {
    return t(`profiles.relations.${relation}`)
}

export const MAX_DEPENDENTS = 10
export const MAX_LABELS = 80
export const MAX_NOTE_LENGTH = 500
export const MAX_NAME_LENGTH = 100
export const MIN_BIRTH_YEAR = 1900

// Języki do wyboru w profilu – tylko te, które obsługuje aplikacja
// (słownik etykiet ?lang=pl|en|uk i języki wydarzeń w EVENT_SCHEMA.md).
// Kody ISO 639-1 – dokładnie tak, jak przyjmuje je backend.
export const PROFILE_LANGUAGES: string[] = ['pl', 'en', 'uk']

// Nazwa języka w języku interfejsu (languages.*)
export function getLanguageName(code: string): string {
    return PROFILE_LANGUAGES.includes(code) ? t(`languages.${code}`) : code.toUpperCase()
}

export function describeAge(age: number | null): string {
    if (age === null) return t('profiles.ageUnknown')
    return t('profiles.age', { count: age })
}

export function describeProfileKind(profile: Pick<Profile, 'kind' | 'relation'>): string {
    if (profile.kind === 'SELF') return t('profiles.yourProfile')
    return profile.relation
        ? t('profiles.dependentWithRelation', { relation: relationLabel(profile.relation) })
        : t('profiles.dependent')
}
