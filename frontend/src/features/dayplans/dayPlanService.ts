import { ApiError, apiRequest } from '../../services/apiClient'
import type { DayPlan, DayPlanItemInput, DayPlanStatus } from './dayPlanTypes'

// Plan na dzień: zaakceptowany, a gdy go nie ma – najnowsza propozycja agenta. null = brak planu.
export async function fetchDayPlan(date: string): Promise<DayPlan | null> {
    try {
        return await apiRequest<DayPlan>(`/api/day-plans?date=${encodeURIComponent(date)}`, { auth: true })
    } catch (error) {
        if (error instanceof ApiError && error.status === 404) return null
        throw error
    }
}

export function updateDayPlan(
    id: string,
    items: DayPlanItemInput[],
    status?: DayPlanStatus
): Promise<DayPlan> {
    return apiRequest<DayPlan>(`/api/day-plans/${id}`, {
        method: 'PUT',
        auth: true,
        body: { items, ...(status ? { status } : {}) },
    })
}

export function deleteDayPlan(id: string): Promise<void> {
    return apiRequest<void>(`/api/day-plans/${id}`, { method: 'DELETE', auth: true })
}
