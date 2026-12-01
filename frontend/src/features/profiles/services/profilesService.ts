// Konto, profil własny, podopieczni, zgoda zdrowotna, słownik etykiet i profil połączony.
// Ścieżki i body dokładnie wg PROFILES_API.md.

import { apiRequest } from '../../../services/apiClient'
import type {
    CombinedProfile,
    CombinedProfileRequest,
    DependentInput,
    HealthConsent,
    Label,
    LabelLanguage,
    Me,
    Profile,
    SelfProfileInput,
} from '../types/profile'

// ---------- Konto ----------

export function fetchMe(): Promise<Me> {
    return apiRequest<Me>('/api/me', { auth: true })
}

export function deleteAccount(): Promise<void> {
    return apiRequest<void>('/api/me', { method: 'DELETE', auth: true })
}

export function giveHealthDataConsent(): Promise<HealthConsent> {
    return apiRequest<HealthConsent>('/api/me/consents/health-data', { method: 'POST', auth: true })
}

// Uwaga: backend usuwa wtedy WSZYSTKIE etykiety NEED z profilu i podopiecznych
export function withdrawHealthDataConsent(): Promise<HealthConsent> {
    return apiRequest<HealthConsent>('/api/me/consents/health-data', { method: 'DELETE', auth: true })
}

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

export function fetchLabels(lang: LabelLanguage = 'pl'): Promise<Label[]> {
    return apiRequest<Label[]>(`/api/labels?lang=${lang}`)
}

// ---------- Profil połączony ----------
// Wejście silnika rekomendacji i agenta głosowego. Na razie nie jest używany w UI –
// przygotowany pod podłączenie do modułu Odkrywaj (wybór osób / grupy → rekomendacje).

export function fetchCombinedProfile(
    request: CombinedProfileRequest,
    lang: LabelLanguage = 'pl'
): Promise<CombinedProfile> {
    return apiRequest<CombinedProfile>(`/api/profiles/combined?lang=${lang}`, {
        method: 'POST',
        body: request,
        auth: true,
    })
}
