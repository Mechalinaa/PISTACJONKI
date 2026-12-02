// „Wybieram się” i „Mój dzień” – backend jest jedynym źródłem prawdy (nic nie trzymamy w localStorage).
// Te same endpointy woła agent głosowy (narzędzia add_event_to_my_day / remove_event_from_my_day).

import { apiRequest } from '../../services/apiClient'
import type { Event } from '../discover/types/event'

export interface ParticipationResult {
    eventId: string
    going: boolean
    changed: boolean
    title: string
    when: string | null
    message: string
}

const path = (eventId: string) => `/api/events/${encodeURIComponent(eventId)}/participation`

export function fetchMyDay(): Promise<Event[]> {
    return apiRequest<Event[]>('/api/events/my-day', { auth: true })
}

export function addParticipation(eventId: string): Promise<ParticipationResult> {
    return apiRequest<ParticipationResult>(path(eventId), { method: 'POST', auth: true })
}

export function removeParticipation(eventId: string): Promise<ParticipationResult> {
    return apiRequest<ParticipationResult>(path(eventId), { method: 'DELETE', auth: true })
}
