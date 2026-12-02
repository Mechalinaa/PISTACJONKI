import { useEffect, useState } from 'react'

import { fetchEventById } from '../../services/eventsService'
import type { Event } from '../discover/types/event'

// Wydarzenia z Planu B (zapis: useSavedEvents(..., 'planB') – same id w localStorage) z pełnymi danymi,
// do pokazania w „Mój dzień” pod planem danego dnia. API nie ma pobierania wielu id naraz – równolegle po jednym.
// Wydarzenia, których już nie ma w bazie, pomijamy.
export function usePlanBEvents(ids: string[]): { events: Event[]; loading: boolean } {
    const key = ids.join(',')
    const [state, setState] = useState<{ key: string; events: Event[]; loading: boolean }>({ key: '', events: [], loading: false })

    useEffect(() => {
        if (!key) {
            setState({ key, events: [], loading: false })
            return
        }
        let cancelled = false
        setState((current) => ({ ...current, loading: true }))
        Promise.all(key.split(',').map((id) => fetchEventById(id).catch(() => null))).then((found) => {
            if (cancelled) return
            setState({ key, events: found.filter((event): event is Event => event !== null), loading: false })
        })
        return () => {
            cancelled = true
        }
    }, [key])

    return { events: state.key === key ? state.events : [], loading: state.loading || state.key !== key }
}
