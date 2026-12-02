// Edycja planu dnia po stronie przeglądarki: podgląd kosztu i konfliktów przed zapisem.
// Ostateczną walidację (godziny wydarzeń, budżet) robi backend przy PUT – tu tylko szybka informacja.

import type { DayPlanItem, DayPlanItemInput } from './dayPlanTypes'
import { localeTag, t } from '../../i18n'

export function toMinutes(time: string): number {
    const [h, m] = time.split(':').map(Number)
    return h * 60 + m
}

export function fromMinutes(minutes: number): string {
    const clamped = Math.max(0, Math.min(23 * 60 + 59, minutes))
    return `${String(Math.floor(clamped / 60)).padStart(2, '0')}:${String(clamped % 60).padStart(2, '0')}`
}

export function toInputs(items: DayPlanItem[]): DayPlanItemInput[] {
    return [...items]
        .sort((a, b) => a.orderIndex - b.orderIndex)
        .map(({ id: _id, orderIndex: _order, ...rest }) => ({ ...rest, startTime: rest.startTime.slice(0, 5), endTime: rest.endTime.slice(0, 5) }))
}

export interface CostSummary {
    total: number | null // suma znanych kosztów; null = żaden nie jest znany
    incomplete: boolean // wydarzenie z nieznaną ceną
}

export function summarizeCost(items: DayPlanItemInput[]): CostSummary {
    let total: number | null = null
    let incomplete = false
    for (const item of items) {
        if (item.estimatedCost !== null && item.estimatedCost !== undefined) total = (total ?? 0) + Number(item.estimatedCost)
        else if (item.type === 'EVENT') incomplete = true
    }
    return { total, incomplete }
}

export function formatCost({ total, incomplete }: CostSummary): string {
    if (total === null) return incomplete ? t('plan.cost.noData') : t('plan.cost.free')
    const text = total === 0 ? t('plan.cost.free') : t('common.price', { amount: total.toLocaleString(localeTag()) })
    return incomplete ? t('plan.cost.plusUnknown', { text }) : text
}

// Konflikty w kolejności listy: początek przed końcem i brak nakładania z poprzednim punktem
export function findConflicts(items: DayPlanItemInput[]): string[] {
    const problems: string[] = []
    items.forEach((item, index) => {
        if (toMinutes(item.startTime) >= toMinutes(item.endTime)) {
            problems.push(t('plan.conflicts.startBeforeEnd', { title: item.title }))
        }
        const previous = items[index - 1]
        if (previous && toMinutes(item.startTime) < toMinutes(previous.endTime)) {
            problems.push(t('plan.conflicts.overlap', { title: item.title, previous: previous.title }))
        }
    })
    return problems
}

// Zmiana kolejności: punkty zamieniają się miejscami, a godziny układamy na nowo od początku pierwszego z nich,
// zachowując czas trwania każdego punktu i przerwę między nimi. Wydarzenia mają stałe godziny – backend
// odrzuci przesunięcie poza godziny wydarzenia, a użytkownik zobaczy komunikat.
export function moveItem(items: DayPlanItemInput[], index: number, direction: -1 | 1): DayPlanItemInput[] {
    const target = index + direction
    if (target < 0 || target >= items.length) return items
    const first = Math.min(index, target)
    const a = items[first]
    const b = items[first + 1]
    const gap = Math.max(0, toMinutes(b.startTime) - toMinutes(a.endTime))
    const start = toMinutes(a.startTime)
    const bDuration = toMinutes(b.endTime) - toMinutes(b.startTime)
    const aDuration = toMinutes(a.endTime) - toMinutes(a.startTime)
    const movedB = { ...b, startTime: fromMinutes(start), endTime: fromMinutes(start + bDuration) }
    const movedA = {
        ...a,
        startTime: fromMinutes(start + bDuration + gap),
        endTime: fromMinutes(start + bDuration + gap + aDuration),
    }
    const result = [...items]
    result[first] = movedB
    result[first + 1] = movedA
    return result
}

export function removeItem(items: DayPlanItemInput[], index: number): DayPlanItemInput[] {
    return items.filter((_, i) => i !== index)
}

export function replaceItem(items: DayPlanItemInput[], index: number, item: DayPlanItemInput): DayPlanItemInput[] {
    return items.map((current, i) => (i === index ? item : current))
}
