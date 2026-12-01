// Identyfikatory opcji pola „Dla kogo szukamy?” (mój profil, podopieczny, grupa).
// Same dane profilu i dopasowanie: hooks/useSearchProfiles.ts i utils/matching.ts.

export const SELF_OPTION_ID = 'self'
export const dependentOptionId = (id: string) => `dependent:${id}`
export const groupOptionId = (id: string) => `group:${id}`

export type ParsedOption =
    | { type: 'profile' }
    | { type: 'dependent'; id: string }
    | { type: 'group'; id: string }

export function parseOptionId(optionId: string): ParsedOption | null {
    if (optionId === SELF_OPTION_ID) return { type: 'profile' }
    const [type, id] = optionId.split(':')
    if (!id) return null
    if (type === 'dependent') return { type: 'dependent', id }
    if (type === 'group') return { type: 'group', id }
    return null
}
