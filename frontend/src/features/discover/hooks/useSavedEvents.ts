import { useEffect, useState } from 'react'

// Zapisane wydarzenia (tylko ich id) trzymamy w localStorage przeglądarki.
// WERSJA DEMO: po dodaniu kont użytkowników zapis przeniesiemy do backendu.

const STORAGE_KEY = 'smartapp.savedEventIds'

function readSavedIds(): string[] {
    try {
        const text = localStorage.getItem(STORAGE_KEY)
        const parsed: unknown = text ? JSON.parse(text) : []
        return Array.isArray(parsed) ? parsed.filter((id) => typeof id === 'string') : []
    } catch {
        return []
    }
}

export function useSavedEvents() {
    const [savedIds, setSavedIds] = useState<string[]>(readSavedIds)

    useEffect(() => {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(savedIds))
    }, [savedIds])

    const isSaved = (id: string) => savedIds.includes(id)

    const toggleSaved = (id: string) => {
        setSavedIds((current) =>
            current.includes(id) ? current.filter((item) => item !== id) : [...current, id]
        )
    }

    return { savedIds, isSaved, toggleSaved }
}
