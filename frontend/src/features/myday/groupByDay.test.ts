import { describe, expect, it } from 'vitest'

import type { Event } from '../discover/types/event'
import { dayLabel, groupByDay } from './groupByDay'

const NOW = new Date('2026-12-02T09:00:00+01:00')

function ev(id: string, start: string, end: string | null = null): Event {
    return { id, title: id, start, end, timeKnown: true, venue: { name: 'X' } } as unknown as Event
}

describe('groupByDay', () => {
    it('labels today, tomorrow and weekdays', () => {
        expect(dayLabel('2026-12-02', '2026-12-02')).toBe('Dzisiaj – 2 grudnia')
        expect(dayLabel('2026-12-03', '2026-12-02')).toBe('Jutro – 3 grudnia')
        expect(dayLabel('2026-12-04', '2026-12-02')).toBe('Piątek – 4 grudnia')
    })

    it('sorts days and events, skips past ones, no empty sections', () => {
        const groups = groupByDay(
            [
                ev('late', '2026-12-04T20:00:00+01:00'),
                ev('early', '2026-12-04T10:00:00+01:00'),
                ev('today', '2026-12-02T18:00:00+01:00'),
                ev('past', '2026-11-30T18:00:00+01:00', '2026-11-30T20:00:00+01:00'),
            ],
            NOW
        )
        expect(groups.map((g) => g.dateKey)).toEqual(['2026-12-02', '2026-12-04'])
        expect(groups[1].events.map((e) => e.id)).toEqual(['early', 'late'])
    })

    it('puts an ongoing multi-day event under today', () => {
        const groups = groupByDay([ev('fair', '2026-11-28T10:00:00+01:00', '2026-12-06T18:00:00+01:00')], NOW)
        expect(groups).toHaveLength(1)
        expect(groups[0].dateKey).toBe('2026-12-02')
    })
})
