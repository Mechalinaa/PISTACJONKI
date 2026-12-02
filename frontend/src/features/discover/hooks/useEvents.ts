import { useEffect, useState } from 'react'

import { fetchEvents } from '../../../services/eventsService'
import type { OfflineReason } from '../../../services/eventsService'
import type { Event, EventQuery } from '../types/event'
import { t, useLanguage } from '../../../i18n'

interface LoadedEvents {
    requestKey: string // dla jakiego zapytania jest ten wynik
    events: Event[]
    offlineDemo: boolean // nie udało się pobrać danych z backendu – pokazujemy dane demo z pliku
    offlineReason: OfflineReason | null // 'unreachable' (serwer nie odpowiada) albo 'cors'
    error: string | null
}

// Pobiera wydarzenia za każdym razem, gdy zmieni się zapytanie.
// Zwraca: listę, stan ładowania, błąd, informację o trybie demo bez połączenia i funkcję „spróbuj ponownie”.
export function useEvents(query: EventQuery) {
    const [result, setResult] = useState<LoadedEvents | null>(null)
    const [retryCounter, setRetryCounter] = useState(0)

    // Zapytanie jako tekst – efekt uruchamia się tylko przy realnej zmianie zapytania
    // + język: po przełączeniu PL/EN pobieramy opisy ponownie (backend tłumaczy wg Accept-Language).
    // Filtry i zapytanie zostają bez zmian – zmienia się tylko klucz żądania.
    const language = useLanguage()
    const queryKey = JSON.stringify(query)
    const requestKey = `${queryKey}#${language}#${retryCounter}`

    useEffect(() => {
        // Jeśli w międzyczasie przyjdzie nowsze zapytanie, wynik starego ignorujemy
        let cancelled = false

        fetchEvents(JSON.parse(queryKey) as EventQuery)
            .then(({ events, offlineDemo, offlineReason }) => {
                if (!cancelled) setResult({ requestKey, events, offlineDemo, offlineReason, error: null })
            })
            .catch((err: unknown) => {
                if (cancelled) return
                const message = err instanceof Error ? err.message : t('events.unknownError')
                setResult({
                    requestKey,
                    events: [],
                    offlineDemo: false,
                    offlineReason: null,
                    error: t('events.loadFailed', { message }),
                })
            })

        return () => {
            cancelled = true
        }
    }, [queryKey, requestKey])

    // Ładujemy, dopóki nie mamy wyniku dla AKTUALNEGO zapytania
    const loading = result?.requestKey !== requestKey

    return {
        events: result?.events ?? [],
        offlineDemo: result?.offlineDemo ?? false,
        offlineReason: result?.offlineReason ?? null,
        error: loading ? null : (result?.error ?? null),
        loading,
        retry: () => setRetryCounter((count) => count + 1),
    }
}
