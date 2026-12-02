import { describe, expect, it } from 'vitest'

import type { DayPlanItemInput } from './dayPlanTypes'
import { findConflicts, formatCost, moveItem, removeItem, summarizeCost } from './planEditing'

function item(title: string, startTime: string, endTime: string, type: DayPlanItemInput['type'] = 'EVENT', estimatedCost: number | null = null): DayPlanItemInput {
    return { title, startTime, endTime, type, estimatedCost, description: null, location: null, address: null, travelTimeMinutes: null, eventId: null, url: null }
}

describe('planEditing', () => {
    it('sums known costs and flags unknown event prices', () => {
        const items = [item('A', '10:00', '11:00', 'EVENT', 30), item('B', '12:00', '13:00', 'EVENT'), item('Obiad', '13:00', '14:00', 'MEAL')]
        expect(summarizeCost(items)).toEqual({ total: 30, incomplete: true })
        expect(formatCost(summarizeCost(items))).toBe('30 zł + wydarzenia bez podanej ceny')
        expect(formatCost(summarizeCost([item('F', '10:00', '11:00', 'EVENT', 0)]))).toBe('bezpłatnie')
    })

    it('detects overlaps and reversed times', () => {
        expect(findConflicts([item('A', '10:00', '12:00'), item('B', '11:00', '13:00')])).toEqual(['„B” nakłada się na „A”.'])
        expect(findConflicts([item('A', '12:00', '10:00')])[0]).toContain('początek musi być przed końcem')
    })

    it('swaps items keeping durations and the gap', () => {
        const moved = moveItem([item('A', '10:00', '11:00'), item('B', '11:30', '13:30')], 1, -1)
        expect(moved.map((i) => [i.title, i.startTime, i.endTime])).toEqual([['B', '10:00', '12:00'], ['A', '12:30', '13:30']])
        expect(findConflicts(moved)).toEqual([])
    })

    it('removes an item', () => {
        expect(removeItem([item('A', '10:00', '11:00'), item('B', '12:00', '13:00')], 0).map((i) => i.title)).toEqual(['B'])
    })
})
