import { useEffect, useState } from 'react'

import { fetchEvents } from '../../../services/eventsService'
import type { Event, EventQuery } from '../types/event'

interface EventsResult {
    requestKey: string // dla jakiego zapytania jest ten wynik
    events: Event[]
    error: string | null
}

// Pobiera wydarzenia za każdym razem, gdy zmieni się zapytanie.
// Zwraca: listę, stan ładowania, błąd i funkcję „spróbuj ponownie”.
export function useEvents(query: EventQuery) {
    const [result, setResult] = useState<EventsResult | null>(null)
    const [retryCounter, setRetryCounter] = useState(0)

    // Zapytanie jako tekst – efekt uruchamia się tylko przy realnej zmianie zapytania
    const queryKey = JSON.stringify(query)
    const requestKey = `${queryKey}#${retryCounter}`

    useEffect(() => {
        // Jeśli w międzyczasie przyjdzie nowsze zapytanie, wynik starego ignorujemy
        let cancelled = false

        fetchEvents(JSON.parse(queryKey) as EventQuery)
            .then((events) => {
                if (!cancelled) setResult({ requestKey, events, error: null })
            })
            .catch((err: unknown) => {
                if (cancelled) return
                const message = err instanceof Error ? err.message : 'Nieznany błąd'
                setResult({
                    requestKey,
                    events: [],
                    error: `Nie udało się pobrać wydarzeń. ${message}`,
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
        error: loading ? null : (result?.error ?? null),
        loading,
        retry: () => setRetryCounter((count) => count + 1),
    }
}
