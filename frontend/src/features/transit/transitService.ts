import { ApiError, apiRequest } from '../../services/apiClient'
import type { DayPlan } from '../dayplans/dayPlanTypes'
import type { ChainResult, ChainStopInput, OriginInput } from './transitTypes'

// Publiczne: łańcuch dojazdów (plan gościa) – nic nie zapisuje na serwerze
export function planTransitChain(origin: OriginInput, date: string, stops: ChainStopInput[], bufferMinutes: number): Promise<ChainResult> {
    return apiRequest<ChainResult>('/api/transit/chain', { method: 'POST', body: { origin, date, stops, bufferMinutes } })
}

export interface AppliedTransit {
    plan: DayPlan
    chain: ChainResult
    addedLegs: number
}

// 🔒 „Jadę komunikacją” w zapisanym planie: backend dopisuje punkty TRANSIT (zastępując poprzednie)
export function applyPlanTransit(planId: string, origin: OriginInput, bufferMinutes: number): Promise<AppliedTransit> {
    return apiRequest<AppliedTransit>(`/api/day-plans/${planId}/transit`, { method: 'POST', auth: true, body: { origin, bufferMinutes } })
}

export function clearPlanTransit(planId: string): Promise<DayPlan> {
    return apiRequest<DayPlan>(`/api/day-plans/${planId}/transit`, { method: 'DELETE', auth: true })
}

// Komunikat dla użytkownika z błędu API tras
export function transitErrorMessage(error: unknown): string {
    if (error instanceof ApiError) {
        switch (error.code) {
            case 'TRANSIT_UNAVAILABLE':
                return 'Planer tras komunikacji jest chwilowo niedostępny. Spróbuj za chwilę.'
            case 'PLACE_NOT_FOUND':
                return 'Nie znaleziono adresu w Trójmieście. Podaj ulicę z numerem albo nazwę dzielnicy.'
            case 'OUTSIDE_AREA':
                return 'Punkt startowy jest poza Trójmiastem – planer obejmuje komunikację ZTM Gdańsk.'
            case 'STOPS_REQUIRED':
                return 'W planie nie ma wydarzeń, do których można dojechać.'
            case 'NETWORK_ERROR':
                return 'Brak połączenia z serwerem.'
        }
        if (error.status === 0) return 'Brak połączenia z serwerem.'
    }
    return 'Nie udało się wyznaczyć trasy. Spróbuj ponownie.'
}
