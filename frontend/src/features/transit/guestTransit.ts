// Dojazdy komunikacją w planie gościa: łańcuch z publicznego /api/transit/chain,
// wynik w localStorage (smartapp.guestPlan.transit, features/dayplans/guestPlan.ts). Używają: panel planu gościa
// i narzędzie klienta agenta add_transit_to_guest_plan.

import { getApiToken } from '../../services/apiClient'
import { getGuestPlan, getGuestTransit, groupGuestPlan, setGuestTransit } from '../dayplans/guestPlan'
import type { GuestPlanDay } from '../dayplans/guestPlan'
import { planTransitChain, transitErrorMessage } from './transitService'
import { chainSummary, chainToItems, stopsFromItems } from './transitPlan'
import type { ChainResult, OriginInput } from './transitTypes'

export async function applyGuestTransit(day: GuestPlanDay, origin: OriginInput, bufferMinutes: number): Promise<ChainResult> {
    const eventItems = day.items.filter((item) => item.type !== 'TRANSIT')
    const chain = await planTransitChain(origin, day.dateKey, stopsFromItems(eventItems), bufferMinutes)
    setGuestTransit(day.dateKey, {
        origin: chain.origin,
        bufferMinutes,
        items: chainToItems(chain),
        warnings: chain.warnings,
        eventIds: eventItems.map((item) => item.eventId).filter((id): id is string => Boolean(id)),
    })
    return chain
}

const LOGGED_IN_TRANSIT = 'Użytkownik jest zalogowany – użyj add_transit_to_my_plan (dojazdy w planie na koncie).'

// Narzędzie klienta add_transit_to_guest_plan: dojazdy komunikacją do wydarzeń z planu gościa na wybrany dzień.
// Punkt startu podaje rozmówca (adres / dzielnica) – lokalizację z przeglądarki bierzemy tylko z przycisku w panelu.
export async function addTransitToGuestPlanTool(parameters: Record<string, unknown>): Promise<string> {
    if (getApiToken()) return LOGGED_IN_TRANSIT
    const origin = String(parameters.origin ?? '').trim()
    if (!origin) return 'Brak punktu startowego. Zapytaj rozmówcę, skąd wyrusza (adres albo dzielnica).'
    const days = groupGuestPlan(getGuestPlan(), getGuestTransit())
    if (days.length === 0) return 'Plan dnia jest pusty – najpierw dodaj wydarzenia (add_event_to_guest_plan).'
    const date = String(parameters.date ?? '').trim()
    const day = date ? days.find((d) => d.dateKey === date) : days.length === 1 ? days[0] : null
    if (!day) {
        return `Ustal dzień: w planie są dni ${days.map((d) => d.dateKey).join(', ')}. Podaj date w formacie RRRR-MM-DD.`
    }
    const buffer = Number(parameters.buffer_minutes ?? 5)
    try {
        const chain = await applyGuestTransit(day, { address: origin }, Number.isFinite(buffer) ? Math.max(0, Math.min(60, buffer)) : 5)
        const added = chain.legs.filter((leg) => leg.status === 'OK' && leg.route).length
        return `Dodano do planu dnia w panelu po lewej dojazdów: ${added}. ${chainSummary(chain)}`
    } catch (error) {
        return `${transitErrorMessage(error)} Nic nie dodano.`
    }
}
