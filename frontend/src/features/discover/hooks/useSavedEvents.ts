import { useState } from 'react'

// Zapisane wydarzenia (tylko ich id) trzymamy w localStorage przeglądarki – OSOBNO dla każdego konta,
// żeby po wylogowaniu i zalogowaniu innej osoby na tym samym urządzeniu nie widziała cudzych zapisów.
// WERSJA DEMO: docelowo zapis przeniesiemy do backendu.

const STORAGE_PREFIX = 'smartapp.savedEventIds:'
// Plan B (wydarzenia pod dachem na deszcz) – osobna lista, niezależna od Planu dnia
const PLAN_B_PREFIX = 'smartapp.planB.savedEventIds:'

// 'day' = Plan dnia (dotychczasowe zapisy, klucz bez zmian), 'planB' = alternatywny plan na deszcz
export type PlanKind = 'day' | 'planB'
// Dawny wspólny klucz (bez id konta) – nie wiadomo, czyje to zapisy, więc go usuwamy
const LEGACY_KEY = 'smartapp.savedEventIds'

function storageKey(userId: string, planKind: PlanKind): string {
    return `${planKind === 'planB' ? PLAN_B_PREFIX : STORAGE_PREFIX}${userId}`
}

function readSavedIds(userId: string | null, planKind: PlanKind): string[] {
    if (!userId) return []
    try {
        localStorage.removeItem(LEGACY_KEY)
        const text = localStorage.getItem(storageKey(userId, planKind))
        const parsed: unknown = text ? JSON.parse(text) : []
        return Array.isArray(parsed) ? parsed.filter((id) => typeof id === 'string') : []
    } catch {
        return []
    }
}

function writeSavedIds(userId: string, planKind: PlanKind, ids: string[]) {
    try {
        localStorage.setItem(storageKey(userId, planKind), JSON.stringify(ids))
    } catch {
        // brak miejsca / tryb prywatny – lista działa do odświeżenia strony
    }
}

interface SavedState {
    userId: string | null
    planKind: PlanKind
    ids: string[]
}

// userId = id zalogowanego konta; null = gość (brak zapisów).
// planKind – który plan: Plan dnia (domyślnie) albo Plan B; listy są od siebie niezależne.
export function useSavedEvents(userId: string | null, planKind: PlanKind = 'day') {
    const [state, setState] = useState<SavedState>(() => ({ userId, planKind, ids: readSavedIds(userId, planKind) }))

    // Zmiana konta (wylogowanie, logowanie innej osoby) lub planu → wczytujemy właściwą listę
    let current = state
    if (state.userId !== userId || state.planKind !== planKind) {
        current = { userId, planKind, ids: readSavedIds(userId, planKind) }
        setState(current)
    }
    const savedIds = current.ids

    const isSaved = (id: string) => savedIds.includes(id)

    const toggleSaved = (id: string) => {
        if (!userId) return
        const ids = savedIds.includes(id) ? savedIds.filter((item) => item !== id) : [...savedIds, id]
        writeSavedIds(userId, planKind, ids)
        setState({ userId, planKind, ids })
    }

    return { savedIds, isSaved, toggleSaved }
}
