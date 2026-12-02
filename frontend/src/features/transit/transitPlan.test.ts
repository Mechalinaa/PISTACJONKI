import { describe, expect, it } from 'vitest'

import type { DayPlanItemInput } from '../dayplans/dayPlanTypes'
import { decodePolyline } from './polyline'
import { chainSummary, chainToItems, parseRoute, routeToItem, stopsFromItems } from './transitPlan'
import type { ChainResult, PlannedRoute, TransitLeg } from './transitTypes'

function leg(mode: string, line: string | null, start: string, end: string, minutes: number, distance = 300): TransitLeg {
    return {
        mode, line, headsign: line ? 'Oliwa' : null, fromName: 'A', toName: 'B', fromLat: 54.38, fromLon: 18.6, toLat: 54.35,
        toLon: 18.65, start, end, durationMin: minutes, distanceM: distance, realTime: false, delayMin: null, geometry: null,
    }
}

const ROUTE: PlannedRoute = {
    from: { label: 'Wrzeszcz', lat: 54.38, lon: 18.6 },
    to: { label: 'Teatr', lat: 54.35, lon: 18.65 },
    itinerary: {
        // 09:35 UTC = 10:35 w Gdańsku (zima, +01:00)
        departure: '2026-12-05T09:35:00Z',
        arrival: '2026-12-05T10:55:00+01:00',
        durationMin: 20,
        walkMin: 10,
        walkDistanceM: 700,
        transfers: 0,
        summary: 'Tramwaj 8',
        legs: [
            leg('WALK', null, '2026-12-05T10:35:00+01:00', '2026-12-05T10:40:00+01:00', 5),
            leg('TRAM', '8', '2026-12-05T10:40:00+01:00', '2026-12-05T10:50:00+01:00', 10, 4000),
            leg('WALK', null, '2026-12-05T10:50:00+01:00', '2026-12-05T10:55:00+01:00', 5),
        ],
    },
}

function event(eventId: string, startTime: string, endTime: string, type: DayPlanItemInput['type'] = 'EVENT'): DayPlanItemInput {
    return { type, eventId: type === 'EVENT' ? eventId : null, title: eventId, startTime, endTime, description: null, location: null, address: null, estimatedCost: null, travelTimeMinutes: null, url: null }
}

describe('transit plan items', () => {
    it('turns a route into a TRANSIT item in Europe/Warsaw time with the route kept as JSON', () => {
        const item = routeToItem(ROUTE)
        expect(item).toMatchObject({
            type: 'TRANSIT',
            title: 'Dojazd: Tramwaj 8',
            startTime: '10:35',
            endTime: '10:55',
            location: 'Wrzeszcz → Teatr',
            travelTimeMinutes: 20,
            eventId: null,
        })
        expect(item.description).toContain('10:40 tramwaj 8 (kier. Oliwa) z: A → B (10 min)')
        expect(parseRoute(item.route)).toEqual(ROUTE)
    })

    it('keeps only legs you can make; late and missing routes stay as warnings', () => {
        const chain: ChainResult = {
            origin: ROUTE.from, date: '2026-12-05', bufferMinutes: 5, allOnTime: false,
            warnings: ['„Jarmark”: nie zdążysz – spóźnienie 20 min.'],
            legs: [
                { index: 0, eventId: 'e1', title: 'Teatr', eventStart: null, status: 'OK', route: ROUTE, alternatives: [], slackMin: null, lateMin: null, warning: null },
                { index: 1, eventId: 'e2', title: 'Jarmark', eventStart: null, status: 'LATE', route: ROUTE, alternatives: [], slackMin: 0, lateMin: 20, warning: 'x' },
                { index: 2, eventId: 'e3', title: 'Muzeum', eventStart: null, status: 'NO_ROUTE', route: null, alternatives: [], slackMin: null, lateMin: null, warning: 'y' },
            ],
        }
        expect(chainToItems(chain)).toHaveLength(1)
        const summary = chainSummary(chain)
        expect(summary).toContain('Na „Teatr”: wyjdź o 10:35, tramwaj 8, na miejscu o 10:55.')
        expect(summary).toContain('nie zdążysz')
        expect(summary).toContain('zaproponuj zmianę planu')
    })

    it('builds chain stops from plan events, departing after the previous item (e.g. a meal)', () => {
        const items = [event('e1', '11:00', '12:00'), event('Obiad', '12:00', '13:00', 'MEAL'), event('e2', '16:00', '18:00'), event('old', '15:00', '15:30', 'TRANSIT')]
        expect(stopsFromItems(items)).toEqual([
            { eventId: 'e1', title: 'e1', start: '11:00', end: '12:00', availableFrom: null },
            { eventId: 'e2', title: 'e2', start: '16:00', end: '18:00', availableFrom: '13:00' },
        ])
    })

    it('ignores broken route JSON', () => {
        expect(parseRoute('{nie json')).toBeNull()
        expect(parseRoute('{"from":{}}')).toBeNull()
        expect(parseRoute(null)).toBeNull()
    })

    it('decodes OTP encoded polylines', () => {
        expect(decodePolyline('_p~iF~ps|U_ulLnnqC_mqNvxq`@')).toEqual([[38.5, -120.2], [40.7, -120.95], [43.252, -126.453]])
        expect(decodePolyline(null)).toEqual([])
    })
})
