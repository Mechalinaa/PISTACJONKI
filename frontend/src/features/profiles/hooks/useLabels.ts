import { useCallback, useMemo } from 'react'

import { useApiData } from '../../../hooks/useApiData'
import { useLanguage } from '../../../i18n'
import type { AppLanguage } from '../../../i18n'
import { fetchLabels } from '../services/profilesService'
import type { Label } from '../types/profile'

// Słownik pobieramy raz na język i współdzielimy między komponentami
const cachedLabels = new Map<AppLanguage, Promise<Label[]>>()

function loadLabels(language: AppLanguage): Promise<Label[]> {
    let cached = cachedLabels.get(language)
    if (!cached) {
        cached = fetchLabels(language).catch((error: unknown) => {
            cachedLabels.delete(language) // przy błędzie pozwalamy spróbować ponownie
            throw error
        })
        cachedLabels.set(language, cached)
    }
    return cached
}

// Słownik etykiet z GET /api/labels?lang=pl|en – nazwy w języku interfejsu (NIE są wpisane w kodzie).
// Kody etykiet (zapisywane w profilu) są niezależne od języka.
export function useLabels() {
    const language = useLanguage()
    const load = useCallback(() => loadLabels(language), [language])
    const { data, error, loading, reload } = useApiData(`labels:${language}`, load)

    const byCode = useMemo(() => {
        const map = new Map<string, Label>()
        for (const label of data ?? []) map.set(label.code, label)
        return map
    }, [data])

    return { labels: data ?? [], byCode, error, loading, reload }
}
