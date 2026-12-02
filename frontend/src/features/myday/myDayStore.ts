// Wspólny stan „Mój dzień” dla całej aplikacji: przycisk „Wybieram się” na każdej karcie i zakładka
// „Mój dzień” czytają tę samą listę. Stan pochodzi z backendu (GET /api/events/my-day) – po każdej
// zmianie i po rozmowie z agentem pobieramy go ponownie, więc odświeżenie strony niczego nie zmienia.

import type { Event } from '../discover/types/event'
import { addParticipation, fetchMyDay, removeParticipation } from './myDayService'
import { i18n, t } from '../../i18n'

export type MyDayStatus = 'idle' | 'loading' | 'ready' | 'error'

export interface MyDayState {
    userId: string | null
    status: MyDayStatus
    events: Event[]
    goingIds: ReadonlySet<string>
    pendingIds: ReadonlySet<string> // trwa zapis dla tych wydarzeń
    error: string | null // ostatni błąd zapisu / pobierania (komunikat dla użytkownika)
}

const EMPTY: MyDayState = {
    userId: null,
    status: 'idle',
    events: [],
    goingIds: new Set(),
    pendingIds: new Set(),
    error: null,
}

let state: MyDayState = EMPTY
const listeners = new Set<() => void>()
// Numer pobrania: starsza odpowiedź nie nadpisze nowszej
let requestCounter = 0

function setState(patch: Partial<MyDayState>) {
    state = { ...state, ...patch }
    listeners.forEach((listener) => listener())
}

export function subscribeMyDay(listener: () => void): () => void {
    listeners.add(listener)
    return () => listeners.delete(listener)
}

export function getMyDayState(): MyDayState {
    return state
}

// Zmiana konta: lista poprzedniego użytkownika znika od razu
export function setMyDayUser(userId: string | null) {
    if (state.userId === userId) return
    requestCounter++
    state = { ...EMPTY, userId }
    listeners.forEach((listener) => listener())
    if (userId) void refreshMyDay()
}

// Zmiana języka: lista zostaje (ten sam stan), tylko pobieramy ją ponownie z opisami w nowym języku
i18n.on('languageChanged', () => {
    if (state.userId) void refreshMyDay()
})

// Wiele przycisków „Wybieram się” nasłuchuje tych samych zdarzeń – jedno zapytanie naraz
let inflight: Promise<void> | null = null

export function refreshMyDay(): Promise<void> {
    if (!inflight) inflight = loadMyDay().finally(() => (inflight = null))
    return inflight
}

async function loadMyDay(): Promise<void> {
    const userId = state.userId
    if (!userId) return
    const request = ++requestCounter
    if (state.status !== 'ready') setState({ status: 'loading' })
    try {
        const events = await fetchMyDay()
        if (request !== requestCounter || state.userId !== userId) return
        setState({ status: 'ready', events, goingIds: new Set(events.map((event) => event.id)), error: null })
    } catch {
        if (request !== requestCounter || state.userId !== userId) return
        setState({ status: state.status === 'ready' ? 'ready' : 'error', error: t('myDay.errors.load') })
    }
}

// Przełącza „Wybieram się”. Stan przycisku zmienia się dopiero po odpowiedzi backendu
// (bez udawanego sukcesu), a lista jest pobierana ponownie, żeby była posortowana jak w backendzie.
export async function toggleGoing(eventId: string): Promise<boolean> {
    if (!state.userId || state.pendingIds.has(eventId)) return false
    const wasGoing = state.goingIds.has(eventId)
    setState({ pendingIds: new Set([...state.pendingIds, eventId]), error: null })
    try {
        if (wasGoing) await removeParticipation(eventId)
        else await addParticipation(eventId)
        const goingIds = new Set(state.goingIds)
        if (wasGoing) goingIds.delete(eventId)
        else goingIds.add(eventId)
        setState({
            goingIds,
            events: wasGoing ? state.events.filter((event) => event.id !== eventId) : state.events,
        })
        await refreshMyDay()
        return true
    } catch {
        setState({ error: wasGoing ? t('myDay.errors.remove') : t('myDay.errors.add') })
        return false
    } finally {
        const pendingIds = new Set(state.pendingIds)
        pendingIds.delete(eventId)
        setState({ pendingIds })
    }
}

// Tylko dla testów
export function resetMyDayStore() {
    requestCounter++
    state = EMPTY
    listeners.clear()
}
