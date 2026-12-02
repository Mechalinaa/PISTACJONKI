import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { Event } from '../discover/types/event'
import type { ChainResult } from './transitTypes'

// Plan gościa żyje w localStorage – w Node podstawiamy prosty magazyn (tylko w teście).
class MemoryStorage {
    private data = new Map<string, string>()
    getItem(key: string) { return this.data.get(key) ?? null }
    setItem(key: string, value: string) { this.data.set(key, value) }
    removeItem(key: string) { this.data.delete(key) }
    clear() { this.data.clear() }
}

function event(id: string, start: string, end: string): Event {
    return {
        id, title: `Wydarzenie ${id}`, start, end, timeKnown: true, url: '', venue: { name: 'Miejsce', address: null },
        price: { isFree: true, min: null },
    } as unknown as Event
}

const ROUTE = {
    from: { label: 'Oliwa', lat: 54.41, lon: 18.56 },
    to: { label: 'Miejsce', lat: 54.35, lon: 18.65 },
    itinerary: {
        departure: '2026-12-05T10:30:00+01:00', arrival: '2026-12-05T10:55:00+01:00', durationMin: 25, walkMin: 10,
        walkDistanceM: 750, transfers: 0, summary: 'Tramwaj 8',
        legs: [{ mode: 'TRAM', line: '8', headsign: null, fromName: 'A', toName: 'B', fromLat: 54.41, fromLon: 18.56, toLat: 54.35,
            toLon: 18.65, start: '2026-12-05T10:35:00+01:00', end: '2026-12-05T10:50:00+01:00', durationMin: 15, distanceM: 4000,
            realTime: false, delayMin: null, geometry: null }],
    },
}

function chainResponse(): ChainResult {
    return {
        origin: ROUTE.from, date: '2026-12-05', bufferMinutes: 5, allOnTime: false,
        warnings: ['„Wydarzenie e2”: nie zdążysz – spóźnienie 20 min.'],
        legs: [
            { index: 0, eventId: 'e1', title: 'Wydarzenie e1', eventStart: '2026-12-05T11:00:00+01:00', status: 'OK', route: ROUTE, alternatives: [], slackMin: null, lateMin: null, warning: null },
            { index: 1, eventId: 'e2', title: 'Wydarzenie e2', eventStart: '2026-12-05T12:10:00+01:00', status: 'LATE', route: ROUTE, alternatives: [], slackMin: 0, lateMin: 20, warning: 'x' },
        ],
    }
}

describe('guest transit (localStorage) and the agent client tool', () => {
    let fetchMock: ReturnType<typeof vi.fn>

    beforeEach(() => {
        vi.resetModules()
        vi.stubGlobal('localStorage', new MemoryStorage())
        fetchMock = vi.fn(async () => new Response(JSON.stringify(chainResponse()), { status: 200, headers: { 'Content-Type': 'application/json' } }))
        vi.stubGlobal('fetch', fetchMock)
    })

    afterEach(() => {
        vi.unstubAllGlobals()
    })

    it('guest: computes the chain via the public API and stores TRANSIT items next to events', async () => {
        const guestPlan = await import('../dayplans/guestPlan')
        const { addTransitToGuestPlanTool } = await import('./guestTransit')
        guestPlan.addToGuestPlan(event('e1', '2026-12-05T11:00:00+01:00', '2026-12-05T12:00:00+01:00'))
        guestPlan.addToGuestPlan(event('e2', '2026-12-05T12:10:00+01:00', '2026-12-05T13:00:00+01:00'))

        const reply = await addTransitToGuestPlanTool({ origin: 'Oliwa', buffer_minutes: 5 })

        expect(reply).toContain('Dodano do planu dnia w panelu po lewej dojazdów: 1.')
        expect(reply).toContain('nie zdążysz')
        const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
        expect(url).toMatch(/\/api\/transit\/chain$/)
        expect(JSON.parse(String(init.body))).toMatchObject({
            origin: { address: 'Oliwa' },
            date: '2026-12-05',
            bufferMinutes: 5,
            stops: [
                { eventId: 'e1', start: '11:00', end: '12:00', availableFrom: null },
                { eventId: 'e2', start: '12:10', end: '13:00', availableFrom: '12:00' },
            ],
        })

        const stored = JSON.parse(localStorage.getItem('smartapp.guestPlan.transit') ?? '{}')
        expect(stored['2026-12-05'].items).toHaveLength(1)
        const [day] = guestPlan.groupGuestPlan(guestPlan.getGuestPlan(), guestPlan.getGuestTransit())
        expect(day.items.map((item) => item.type)).toEqual(['TRANSIT', 'EVENT', 'EVENT'])
        expect(day.transit?.warnings).toHaveLength(1)

        // nowe wydarzenie w planie -> stare trasy nie pasują (panel prosi o ponowne wyznaczenie)
        guestPlan.addToGuestPlan(event('e3', '2026-12-05T16:00:00+01:00', '2026-12-05T17:00:00+01:00'))
        const [changed] = guestPlan.groupGuestPlan(guestPlan.getGuestPlan(), guestPlan.getGuestTransit())
        expect(changed.transit).toBeNull()
        expect(changed.items.every((item) => item.type === 'EVENT')).toBe(true)
    })

    it('guest: asks for the day when the plan has several days and for the origin when missing', async () => {
        const guestPlan = await import('../dayplans/guestPlan')
        const { addTransitToGuestPlanTool } = await import('./guestTransit')
        expect(await addTransitToGuestPlanTool({ origin: 'Oliwa' })).toContain('Plan dnia jest pusty')
        guestPlan.addToGuestPlan(event('e1', '2026-12-05T11:00:00+01:00', '2026-12-05T12:00:00+01:00'))
        guestPlan.addToGuestPlan(event('e9', '2026-12-06T11:00:00+01:00', '2026-12-06T12:00:00+01:00'))
        expect(await addTransitToGuestPlanTool({})).toContain('Zapytaj rozmówcę, skąd wyrusza')
        expect(await addTransitToGuestPlanTool({ origin: 'Oliwa' })).toContain('2026-12-05, 2026-12-06')
        expect(fetchMock).not.toHaveBeenCalled()
    })

    it('guest: planner unavailable -> clear message, nothing stored', async () => {
        fetchMock.mockImplementation(async () => new Response(JSON.stringify({ status: 503, code: 'TRANSIT_UNAVAILABLE' }), { status: 503 }))
        const guestPlan = await import('../dayplans/guestPlan')
        const { addTransitToGuestPlanTool } = await import('./guestTransit')
        guestPlan.addToGuestPlan(event('e1', '2026-12-05T11:00:00+01:00', '2026-12-05T12:00:00+01:00'))
        const reply = await addTransitToGuestPlanTool({ origin: 'Oliwa' })
        expect(reply).toBe('Planer tras komunikacji jest chwilowo niedostępny. Spróbuj za chwilę. Nic nie dodano.')
        expect(localStorage.getItem('smartapp.guestPlan.transit')).toBeNull()
    })

    it('logged in: the guest tool refuses and points to the account plan tool', async () => {
        const api = await import('../../services/apiClient')
        const { addTransitToGuestPlanTool } = await import('./guestTransit')
        api.setApiToken('token-zalogowanego')
        expect(await addTransitToGuestPlanTool({ origin: 'Oliwa' })).toContain('add_transit_to_my_plan')
        expect(fetchMock).not.toHaveBeenCalled()
    })
})
