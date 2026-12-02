// Jednorazowy adres rozmowy z agentem: GET /api/elevenlabs/signed-url (docs/ELEVENLABS_AGENT.md §6–7).
//
// - Endpoint jest publiczny (token opcjonalny, 401 nie występuje) – wysyłamy bez tokenu.
// - Klucz ElevenLabs zna tylko backend; przeglądarka dostaje krótko ważny adres wss://.
// - Adres traktujemy jak hasło: nie logujemy go i nigdzie nie zapisujemy. Nowy przed każdą rozmową.
// - 429: komunikat z czasem oczekiwania, BEZ automatycznego ponawiania.

import { IS_BACKEND_CONFIGURED, apiUrl } from '../../../services/apiConfig'
import { getApiToken } from '../../../services/apiClient'
import type { VoiceError } from '../types/voice'

export class VoiceServiceError extends Error {
    readonly voiceError: VoiceError

    constructor(voiceError: VoiceError) {
        super(voiceError.kind)
        this.name = 'VoiceServiceError'
        this.voiceError = voiceError
    }
}

const UNAVAILABLE: VoiceError = {
    kind: 'unavailable',
    message: 'Asystent głosowy jest chwilowo niedostępny. Możesz szukać wydarzeń ręcznie.',
}

function minutesText(seconds: number): string {
    const minutes = Math.max(1, Math.ceil(seconds / 60))
    return minutes === 1 ? '1 minutę' : minutes < 5 ? `${minutes} minuty` : `${minutes} minut`
}

async function rateLimitError(response: Response): Promise<VoiceError> {
    let code: string | undefined
    let retryAfterSeconds: number | undefined
    try {
        const body = (await response.json()) as { code?: string; retryAfterSeconds?: number }
        code = body.code
        retryAfterSeconds = body.retryAfterSeconds
    } catch {
        // brak treści – zostaje nagłówek Retry-After
    }
    const header = Number(response.headers.get('Retry-After'))
    const seconds = retryAfterSeconds ?? (Number.isFinite(header) && header > 0 ? header : 60)

    if (code === 'DAILY_LIMIT_REACHED') {
        return {
            kind: 'daily-limit',
            message: 'Dzienny limit rozmów głosowych się wyczerpał. Wyszukiwanie działa dalej bez głosu.',
        }
    }
    return {
        kind: 'rate-limited',
        message: `Za dużo rozmów w krótkim czasie. Spróbuj ponownie za ${minutesText(seconds)}.`,
    }
}

export interface SignedSession {
    signedUrl: string
    userToken: string // '' = gość (narzędzia z kontem odpowiedzą „zaloguj się”)
}

export async function fetchSignedUrl(): Promise<SignedSession> {
    // Bez adresu backendu (tryb demo) nie ma skąd wziąć signed URL
    if (!IS_BACKEND_CONFIGURED) {
        console.warn('[Asystent głosowy] Brak VITE_API_URL w frontend/.env.local – nie ma skąd pobrać signed URL.')
        throw new VoiceServiceError(UNAVAILABLE)
    }

    let response: Response
    try {
        // Zalogowany: backend wydaje razem z adresem jednorazowy token sesji agenta (userToken).
        // Agent odsyła go w nagłówku X-Agent-Session – tożsamość ustala backend, nie model.
        const token = getApiToken()
        response = await fetch(apiUrl('/api/elevenlabs/signed-url'), {
            headers: { Accept: 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
            cache: 'no-store',
        })
    } catch {
        throw new VoiceServiceError({
            kind: 'network',
            message: 'Brak połączenia z serwerem aplikacji. Sprawdź internet i spróbuj ponownie.',
        })
    }

    if (response.status === 429) throw new VoiceServiceError(await rateLimitError(response))
    if (response.status === 502 || response.status === 503 || response.status === 504) {
        throw new VoiceServiceError(UNAVAILABLE)
    }
    if (!response.ok) {
        throw new VoiceServiceError({ kind: 'unavailable', message: 'Nie udało się uruchomić rozmowy.' })
    }

    const body = (await response.json().catch(() => null)) as { signedUrl?: unknown; userToken?: unknown } | null
    if (!body || typeof body.signedUrl !== 'string' || !body.signedUrl.startsWith('wss://')) {
        throw new VoiceServiceError({ kind: 'unavailable', message: 'Nie udało się uruchomić rozmowy.' })
    }
    return { signedUrl: body.signedUrl, userToken: typeof body.userToken === 'string' ? body.userToken : '' }
}
