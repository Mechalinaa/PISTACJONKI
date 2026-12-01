import { useState } from 'react'

// Zapisane wydarzenia (tylko ich id) trzymamy w localStorage przeglądarki – OSOBNO dla każdego konta,
// żeby po wylogowaniu i zalogowaniu innej osoby na tym samym urządzeniu nie widziała cudzych zapisów.
// WERSJA DEMO: docelowo zapis przeniesiemy do backendu.

const STORAGE_PREFIX = 'smartapp.savedEventIds:'
// Dawny wspólny klucz (bez id konta) – nie wiadomo, czyje to zapisy, więc go usuwamy
const LEGACY_KEY = 'smartapp.savedEventIds'

function storageKey(userId: string): string {
    return `${STORAGE_PREFIX}${userId}`
}

function readSavedIds(userId: string | null): string[] {
    if (!userId) return []
    try {
        localStorage.removeItem(LEGACY_KEY)
        const text = localStorage.getItem(storageKey(userId))
        const parsed: unknown = text ? JSON.parse(text) : []
        return Array.isArray(parsed) ? parsed.filter((id) => typeof id === 'string') : []
    } catch {
        return []
    }
}

function writeSavedIds(userId: string, ids: string[]) {
    try {
        localStorage.setItem(storageKey(userId), JSON.stringify(ids))
    } catch {
        // brak miejsca / tryb prywatny – lista działa do odświeżenia strony
    }
}

interface SavedState {
    userId: string | null
    ids: string[]
}

// userId = id zalogowanego konta; null = gość (brak zapisów)
export function useSavedEvents(userId: string | null) {
    const [state, setState] = useState<SavedState>(() => ({ userId, ids: readSavedIds(userId) }))

    // Zmiana konta (wylogowanie, logowanie innej osoby) → wczytujemy listę tego konta
    let current = state
    if (state.userId !== userId) {
        current = { userId, ids: readSavedIds(userId) }
        setState(current)
    }
    const savedIds = current.ids

    const isSaved = (id: string) => savedIds.includes(id)

    const toggleSaved = (id: string) => {
        if (!userId) return
        const ids = savedIds.includes(id) ? savedIds.filter((item) => item !== id) : [...savedIds, id]
        writeSavedIds(userId, ids)
        setState({ userId, ids })
    }

    return { savedIds, isSaved, toggleSaved }
}
