// Wielojęzyczność interfejsu (PL / EN) – JEDNO miejsce z globalnym stanem języka.
//
// - Teksty interfejsu: locales/pl.json i locales/en.json (react-i18next, hook useTranslation()).
// - Język startowy czytamy SYNCHRONICZNIE z localStorage przed pierwszym renderem, a słowniki
//   są wbudowane w bundle – dzięki temu nie ma mignięcia polskich tekstów przy wersji angielskiej.
// - Ten sam język trafia do backendu w nagłówku Accept-Language (languageHeaders() – wołają go
//   apiClient, eventsService i voiceService) oraz do agenta głosowego (zmienna ui_language).
// - Nazwy własne (wydarzenia, miejsca, ulice, dzielnice, „GdańskSięDzieje”) NIE są w słownikach –
//   pochodzą z danych i zawsze zostają w oryginale.

import i18n from 'i18next'
import { initReactI18next, useTranslation } from 'react-i18next'

import en from './locales/en.json'
import pl from './locales/pl.json'

export type AppLanguage = 'pl' | 'en'

export const LANGUAGES: AppLanguage[] = ['pl', 'en']
export const DEFAULT_LANGUAGE: AppLanguage = 'pl'
const STORAGE_KEY = 'gsd.language'

function isLanguage(value: unknown): value is AppLanguage {
    return value === 'pl' || value === 'en'
}

// localStorage może rzucić wyjątek (tryb prywatny, zablokowane dane strony) – wtedy język domyślny
function readStoredLanguage(): AppLanguage {
    try {
        const stored = window.localStorage.getItem(STORAGE_KEY)
        return isLanguage(stored) ? stored : DEFAULT_LANGUAGE
    } catch {
        return DEFAULT_LANGUAGE
    }
}

function storeLanguage(language: AppLanguage) {
    try {
        window.localStorage.setItem(STORAGE_KEY, language)
    } catch {
        // brak zapisu = po odświeżeniu wrócimy do języka domyślnego
    }
}

const initialLanguage = typeof window === 'undefined' ? DEFAULT_LANGUAGE : readStoredLanguage()

void i18n.use(initReactI18next).init({
    resources: { pl: { translation: pl }, en: { translation: en } },
    lng: initialLanguage,
    fallbackLng: DEFAULT_LANGUAGE,
    supportedLngs: LANGUAGES,
    interpolation: { escapeValue: false }, // React sam escapuje
    returnNull: false,
    initAsync: false, // słowniki są w bundle – init synchroniczny, pierwszy render już w dobrym języku
})

if (typeof document !== 'undefined') document.documentElement.lang = initialLanguage

i18n.on('languageChanged', (language) => {
    if (typeof document !== 'undefined') document.documentElement.lang = language
})

export function getLanguage(): AppLanguage {
    return isLanguage(i18n.language) ? i18n.language : DEFAULT_LANGUAGE
}

export function setLanguage(language: AppLanguage) {
    if (language === getLanguage()) return
    storeLanguage(language)
    void i18n.changeLanguage(language)
}

// Znacznik BCP 47 do Intl (daty, liczby, sortowanie)
export function localeTag(language: AppLanguage = getLanguage()): string {
    return language === 'en' ? 'en-GB' : 'pl-PL'
}

// Nagłówki z językiem – dołączane do KAŻDEGO żądania do backendu
export function languageHeaders(): Record<string, string> {
    return { 'Accept-Language': getLanguage() }
}

// Aktualny język w komponencie (rerender po zmianie)
export function useLanguage(): AppLanguage {
    const { i18n: instance } = useTranslation()
    return isLanguage(instance.language) ? instance.language : DEFAULT_LANGUAGE
}

export { i18n }
export const t = i18n.t.bind(i18n)
