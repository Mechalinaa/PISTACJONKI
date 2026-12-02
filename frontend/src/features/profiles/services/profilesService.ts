// Profil własny, podopieczni, słownik etykiet i profil połączony.
// Ścieżki i body dokładnie wg PROFILES_API.md.
// Konto i zgoda zdrowotna (/api/me, /api/me/consents) są w features/auth/accountService.ts.

import { getLanguage } from '../../../i18n'
import { apiRequest } from '../../../services/apiClient'
import type {
    CombinedProfile,
    CombinedProfileRequest,
    DependentInput,
    Label,
    LabelLanguage,
    Profile,
    SelfProfileInput,
} from '../types/profile'

// ---------- Profil własny ----------

export function fetchOwnProfile(): Promise<Profile> {
    return apiRequest<Profile>('/api/me/profile', { auth: true })
}

// PUT = pełna zamiana: `input` zawiera wszystkie pola formularza
export function updateOwnProfile(input: SelfProfileInput): Promise<Profile> {
    return apiRequest<Profile>('/api/me/profile', { method: 'PUT', body: input, auth: true })
}

// ---------- Podopieczni ----------

export function fetchDependents(): Promise<Profile[]> {
    return apiRequest<Profile[]>('/api/me/dependents', { auth: true })
}

export function fetchDependent(id: string): Promise<Profile> {
    return apiRequest<Profile>(`/api/me/dependents/${encodeURIComponent(id)}`, { auth: true })
}

export function createDependent(input: DependentInput): Promise<Profile> {
    return apiRequest<Profile>('/api/me/dependents', { method: 'POST', body: input, auth: true })
}

export function updateDependent(id: string, input: DependentInput): Promise<Profile> {
    return apiRequest<Profile>(`/api/me/dependents/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: input,
        auth: true,
    })
}

export function deleteDependent(id: string): Promise<void> {
    return apiRequest<void>(`/api/me/dependents/${encodeURIComponent(id)}`, {
        method: 'DELETE',
        auth: true,
    })
}

// ---------- Słownik etykiet (publiczny – bez tokenu) ----------

export function fetchLabels(lang: LabelLanguage = getLanguage()): Promise<Label[]> {
    return apiRequest<Label[]>(`/api/labels?lang=${lang}`)
}

// ---------- Profil połączony ----------
// Wejście silnika rekomendacji i agenta głosowego. Używany w module Odkrywaj
// (tryb „Dopasuj do mnie”: wybór osoby / podopiecznego / grupy → features/discover/utils/matching.ts).

export function fetchCombinedProfile(
    request: CombinedProfileRequest,
    lang: LabelLanguage = getLanguage()
): Promise<CombinedProfile> {
    return apiRequest<CombinedProfile>(`/api/profiles/combined?lang=${lang}`, {
        method: 'POST',
        body: request,
        auth: true,
    })
}
