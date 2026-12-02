// Plan dnia (GET/PUT /api/day-plans) – kontrakt: docs/DAY_PLANS_API.md. Godziny „HH:mm” (Europe/Warsaw).

export type DayPlanStatus = 'DRAFT' | 'ACCEPTED'
export type DayPlanItemType = 'EVENT' | 'MEAL' | 'BREAK' | 'FREE_TIME' | 'OTHER'

export interface DayPlanItem {
    id: string
    orderIndex: number
    type: DayPlanItemType
    title: string
    description: string | null
    startTime: string
    endTime: string
    location: string | null
    address: string | null
    estimatedCost: number | null // null = nieznany
    travelTimeMinutes: number | null
    eventId: string | null
    url: string | null
}

export interface DayPlan {
    id: string
    date: string
    status: DayPlanStatus
    startTime: string
    endTime: string
    activityCount: number
    totalEstimatedCost: number | null
    costIncomplete: boolean
    budget: number | null
    summary: string | null
    items: DayPlanItem[]
    createdAt: string
    updatedAt: string
}

// Punkt w edycji (PUT) – bez id i kolejności, kolejność = kolejność listy
export type DayPlanItemInput = Omit<DayPlanItem, 'id' | 'orderIndex'>

export const ITEM_TYPE_LABELS: Record<DayPlanItemType, string> = {
    EVENT: 'Wydarzenie',
    MEAL: 'Posiłek',
    BREAK: 'Odpoczynek',
    FREE_TIME: 'Czas wolny',
    OTHER: 'Inne',
}
