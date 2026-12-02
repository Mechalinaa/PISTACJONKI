// Przyjazne komunikaty dla kodów błędów z PROFILES_API.md (sekcja 9) – w języku interfejsu.
// Logika opiera się na `code`, nigdy na polu `detail` z backendu. Teksty: i18n/locales (errors.*).

import { ApiError } from './apiClient'
import { i18n, t } from '../i18n'

export function describeApiError(error: unknown): string {
    if (!(error instanceof ApiError)) return t('errors.codes.GENERIC')
    if (error.status >= 500) return t('errors.codes.SERVER')
    const key = `errors.codes.${error.code}`
    return i18n.exists(key) ? t(key) : t('errors.codes.GENERIC')
}

// Nazwy pól, które backend uznał za błędne, np. ["Nazwa", "Rok urodzenia"]
export function describeFieldErrors(error: unknown): string[] {
    if (!(error instanceof ApiError)) return []
    const fields = error.fieldErrors.map((entry) => {
        const field = entry.split(':')[0].split('[')[0].trim()
        const key = `errors.fields.${field}`
        return i18n.exists(key) ? t(key) : field
    })
    return [...new Set(fields)]
}
