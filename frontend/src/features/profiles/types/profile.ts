// Typy zgodne z PROFILES_API.md (sekcje 3–5 i 8).
// Daty to tekst ISO 8601 UTC, id to UUID (tekst).

export type ProfileKind = 'SELF' | 'DEPENDENT'

export type Relation = 'CHILD' | 'SENIOR' | 'PARTNER' | 'OTHER'

// Profil zwracany przez GET /api/me/profile i /api/me/dependents
export interface Profile {
    id: string
    kind: ProfileKind
    displayName: string
    relation: Relation | null // null u profilu własnego
    birthYear: number | null
    age: number | null // liczy backend, NIE wysyłamy
    maxBudget: number | null // zł na osobę; null = nie podano (to nie jest 0)
    languages: string[]
    labels: string[] // kody etykiet, np. "interest.muzyka"
    note: string | null
    needsVisibleToGroups: boolean | null // tylko profil własny, u podopiecznego null
    createdAt: string
    updatedAt: string
}

// GET /api/me
export interface Me {
    id: string
    email: string
    hasPassword: boolean
    googleLinked: boolean
    healthDataConsent: boolean
    healthDataConsentAt: string | null
    profile: Profile
}

// Odpowiedź POST / DELETE /api/me/consents/health-data
export interface HealthConsent {
    healthDataConsent: boolean
    healthDataConsentAt: string | null
}

// Body PUT /api/me/profile – PEŁNA zamiana, zawsze wysyłamy wszystkie pola
export interface SelfProfileInput {
    displayName: string
    birthYear: number | null
    maxBudget: number | null
    languages: string[]
    labels: string[]
    note: string | null
    needsVisibleToGroups: boolean
}

// Body POST / PUT /api/me/dependents – również pełna zamiana
export interface DependentInput {
    displayName: string
    relation: Relation
    birthYear: number | null
    maxBudget: number | null
    languages: string[]
    labels: string[]
    note: string | null
}

// Który profil edytuje formularz
export type ProfileTarget =
    | { type: 'self' }
    | { type: 'dependent'; id: string }
    | { type: 'newDependent' }

// ---------- Słownik etykiet (GET /api/labels) ----------

export type LabelType = 'INTEREST' | 'NEED' | 'PREFERENCE'

// Warunek w eventMapping: true/false, lista wartości albo przedział godzin
export type EventMappingCondition = boolean | string[] | { min: number; max: number }

// Maszynowy opis dopasowania etykiety do pól wydarzenia (dla silnika rekomendacji)
export interface EventMapping {
    anyOf?: EventMapping[]
    [field: string]: EventMappingCondition | EventMapping[] | undefined
}

export interface Label {
    code: string
    type: LabelType
    name: string
    matchable: boolean // false = brak odpowiednika w danych wydarzeń (to NIE błąd)
    eventMapping: EventMapping
    mappingNote: string | null
}

export type LabelLanguage = 'pl' | 'en' | 'uk'

// ---------- Profil połączony (POST /api/profiles/combined) ----------

// Warianty body: same profileIds, sam groupId albo groupId + profileIds
export type CombinedProfileRequest =
    | { profileIds: string[]; groupId?: undefined }
    | { groupId: string; profileIds?: string[] }

export interface CombinedMember {
    profileId: string
    displayName: string
    kind: ProfileKind
    relation: Relation | null
    age: number | null
}

export interface CombinedLabelRef {
    code: string
    name: string
    matchable: boolean
    eventMapping: EventMapping
}

export interface CombinedLabelCount extends CombinedLabelRef {
    count: number
}

export interface CombinedProfile {
    members: CombinedMember[]
    interests: {
        common: string[] // kody, które ma KAŻDA osoba
        all: CombinedLabelCount[]
    }
    needs: CombinedLabelRef[] // suma, bez przypisania do osób – twarde warunki
    preferences: CombinedLabelCount[]
    maxBudgetPerPerson: number | null // null = brak limitu (nie 0 zł)
    languages: string[] | null // null = nikt nie podał, [] = brak wspólnego języka
    ages: {
        min: number | null
        max: number | null
        unknownCount: number
        hasChildUnder: Record<string, boolean> // {"6": bool, "12": bool}
    }
    unmatchableNeeds: string[]
}
