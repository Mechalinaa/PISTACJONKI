// Grupy, członkowie i zaproszenia – ścieżki dokładnie wg PROFILES_API.md (sekcja 6).
// Wszystkie endpointy wymagają logowania. Uprawnień pilnuje backend – frontend
// tylko nie pokazuje akcji, których użytkownik i tak nie może wykonać.

import { apiRequest } from '../../../services/apiClient'
import type { GroupDetails, GroupSummary, InviteCode } from '../types/group'

const groupPath = (id: string) => `/api/groups/${encodeURIComponent(id)}`

export function fetchGroups(): Promise<GroupSummary[]> {
    return apiRequest<GroupSummary[]>('/api/groups', { auth: true })
}

export function createGroup(name: string): Promise<GroupDetails> {
    return apiRequest<GroupDetails>('/api/groups', { method: 'POST', body: { name }, auth: true })
}

export function fetchGroup(id: string): Promise<GroupDetails> {
    return apiRequest<GroupDetails>(groupPath(id), { auth: true })
}

export function renameGroup(id: string, name: string): Promise<GroupDetails> {
    return apiRequest<GroupDetails>(groupPath(id), { method: 'PATCH', body: { name }, auth: true })
}

export function deleteGroup(id: string): Promise<void> {
    return apiRequest<void>(groupPath(id), { method: 'DELETE', auth: true })
}

// Nowy kod unieważnia poprzedni
export function generateInviteCode(id: string): Promise<InviteCode> {
    return apiRequest<InviteCode>(`${groupPath(id)}/invite-code`, { method: 'POST', auth: true })
}

// Dołączenie profilem własnym. Ponowne dołączenie zwraca 200 i niczego nie zmienia.
export function joinGroup(code: string): Promise<GroupDetails> {
    return apiRequest<GroupDetails>('/api/groups/join', { method: 'POST', body: { code }, auth: true })
}

// Dodanie SWOJEGO podopiecznego (użytkownicy dołączają tylko kodem)
export function addDependentToGroup(groupId: string, profileId: string): Promise<GroupDetails> {
    return apiRequest<GroupDetails>(`${groupPath(groupId)}/members`, {
        method: 'POST',
        body: { profileId },
        auth: true,
    })
}

export function removeGroupMember(groupId: string, profileId: string): Promise<void> {
    return apiRequest<void>(`${groupPath(groupId)}/members/${encodeURIComponent(profileId)}`, {
        method: 'DELETE',
        auth: true,
    })
}

// Wyjście razem z moimi podopiecznymi; zmianą właściciela zajmuje się backend
export function leaveGroup(groupId: string): Promise<void> {
    return apiRequest<void>(`${groupPath(groupId)}/leave`, { method: 'POST', auth: true })
}
