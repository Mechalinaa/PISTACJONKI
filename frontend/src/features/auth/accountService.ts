// Konto zalogowanego użytkownika (PROFILES_API.md, sekcja 3):
// dane konta, usunięcie konta i zgoda na przetwarzanie danych o zdrowiu.
// Profil (/api/me/profile), podopieczni i grupy są w modułach profiles i groups.

import { apiRequest } from '../../services/apiClient'
import type { HealthConsent, Me } from '../profiles/types/profile'

export function fetchMe(): Promise<Me> {
    return apiRequest<Me>('/api/me', { auth: true })
}

// Usuwa konto, profil własny, podopiecznych i członkostwa (grupy przejmuje backend)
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
