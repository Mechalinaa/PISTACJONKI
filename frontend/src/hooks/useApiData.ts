import { useEffect, useState } from 'react'

import { ApiError, toApiError } from '../services/apiClient'

interface LoadedState<T> {
    key: string
    requestKey: string
    data: T | null
    error: ApiError | null
}

// Pobiera dane z API, gdy zmieni się `key`. key === null → nic nie pobieramy.
// `load` musi być stabilną funkcją (zdefiniowaną poza komponentem albo przez useCallback).
//
// Zwraca: data (ostatnie poprawnie pobrane dane), error, loading oraz reload().
export function useApiData<T>(key: string | null, load: () => Promise<T>) {
    const [state, setState] = useState<LoadedState<T> | null>(null)
    const [reloadCounter, setReloadCounter] = useState(0)

    const requestKey = key === null ? null : `${key}#${reloadCounter}`

    useEffect(() => {
        if (key === null || requestKey === null) return
        let cancelled = false

        load()
            .then((data) => {
                if (!cancelled) setState({ key, requestKey, data, error: null })
            })
            .catch((error: unknown) => {
                if (!cancelled) {
                    setState((previous) => ({
                        key,
                        requestKey,
                        // przy błędzie odświeżania zostawiamy poprzednie dane tego samego zasobu
                        data: previous?.key === key ? previous.data : null,
                        error: toApiError(error),
                    }))
                }
            })

        return () => {
            cancelled = true
        }
    }, [key, requestKey, load])

    const loading = requestKey !== null && state?.requestKey !== requestKey

    return {
        // dane innego zasobu (np. poprzedniej grupy) nie są zwracane
        data: state?.key === key ? state.data : null,
        error: loading ? null : (state?.error ?? null),
        loading,
        reload: () => setReloadCounter((count) => count + 1),
    }
}
