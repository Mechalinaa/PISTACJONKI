// Tłumaczenie tekstów z backendu WYŁĄCZNIE DO WYŚWIETLENIA (POST /api/translations).
//
// Dla danych edytowanych i odsyłanych do API (plan dnia: GET → edycja → PUT): w stanie zostaje oryginał,
// a komponent pokazuje translate(text). Dzięki temu zapis nigdy nie nadpisze danych tłumaczeniem.
// PL, gość (endpoint wymaga logowania) albo błąd = oryginalne teksty.

import { useEffect, useMemo, useState } from 'react'

import { apiRequest, getApiToken } from '../services/apiClient'
import { IS_BACKEND_CONFIGURED } from '../services/apiConfig'
import { useLanguage } from './index'

interface TranslateResponse {
    language: string
    translations: string[]
}

// Wspólny cache w pamięci karty: język → (tekst → tłumaczenie)
const cache = new Map<string, Map<string, string>>()

export function useDisplayTranslations(texts: (string | null | undefined)[]): (text: string | null) => string | null {
    const language = useLanguage()
    // Porównujemy treść, nie referencję tablicy (komponent tworzy nową przy każdym renderze)
    const textsKey = JSON.stringify(texts.filter((text): text is string => typeof text === 'string' && text.trim() !== ''))
    const unique = useMemo(() => [...new Set(JSON.parse(textsKey) as string[])], [textsKey])
    const [version, setVersion] = useState(0)

    useEffect(() => {
        if (language === 'pl' || !IS_BACKEND_CONFIGURED || !getApiToken()) return
        const known = cache.get(language) ?? new Map<string, string>()
        cache.set(language, known)
        const missing = unique.filter((text) => !known.has(text))
        if (missing.length === 0) return
        let cancelled = false
        apiRequest<TranslateResponse>('/api/translations', { method: 'POST', auth: true, body: { texts: missing.slice(0, 50) } })
            .then((response) => {
                missing.slice(0, 50).forEach((text, index) => known.set(text, response.translations[index] ?? text))
                if (!cancelled) setVersion((value) => value + 1)
            })
            .catch(() => {
                // brak tłumaczenia = oryginał
            })
        return () => {
            cancelled = true
        }
    }, [language, unique])

    return useMemo(() => {
        const known = language === 'pl' ? undefined : cache.get(language)
        return (text: string | null) => (text === null ? null : (known?.get(text) ?? text))
        // eslint-disable-next-line react-hooks/exhaustive-deps -- version = nowe tłumaczenia w cache
    }, [language, version])
}
