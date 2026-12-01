import { useMemo } from 'react'

import { useApiData } from '../../../hooks/useApiData'
import { fetchLabels } from '../services/profilesService'
import type { Label } from '../types/profile'

// Słownik pobieramy raz i współdzielimy między komponentami
let cachedLabels: Promise<Label[]> | null = null

function loadLabels(): Promise<Label[]> {
    if (!cachedLabels) {
        cachedLabels = fetchLabels('pl').catch((error: unknown) => {
            cachedLabels = null // przy błędzie pozwalamy spróbować ponownie
            throw error
        })
    }
    return cachedLabels
}

// Słownik etykiet z GET /api/labels?lang=pl (nazwy NIE są wpisane w kodzie)
export function useLabels() {
    const { data, error, loading, reload } = useApiData('labels:pl', loadLabels)

    const byCode = useMemo(() => {
        const map = new Map<string, Label>()
        for (const label of data ?? []) map.set(label.code, label)
        return map
    }, [data])

    return { labels: data ?? [], byCode, error, loading, reload }
}
