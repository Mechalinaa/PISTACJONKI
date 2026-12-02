// Jednorazowy adres rozmowy z agentem: GET /api/elevenlabs/signed-url (docs/ELEVENLABS_AGENT.md §6–7).
//
// - Endpoint jest publiczny (token opcjonalny, 401 nie występuje) – wysyłamy bez tokenu.
// - Klucz ElevenLabs zna tylko backend; przeglądarka dostaje krótko ważny adres wss://.
// - Adres traktujemy jak hasło: nie logujemy go i nigdzie nie zapisujemy. Nowy przed każdą rozmową.
// - 429: komunikat z czasem oczekiwania, BEZ automatycznego ponawiania.

import { IS_BACKEND_CONFIGURED, apiUrl } from '../../../services/apiConfig'
import { getApiToken } from '../../../services/apiClient'
import { languageHeaders } from '../../../i18n'
import type { VoiceError } from '../types/voice'
import { t } from '../../../i18n'

export class VoiceServiceError extends Error {
    readonly voiceError: VoiceError

    constructor(voiceError: VoiceError) {
        super(voiceError.kind)
        this.name = 'VoiceServiceError'
        this.voiceError = voiceError
    }
}

// Funkcja, nie stała – komunikat w języku wybranym w chwili błędu
const unavailable = (): VoiceError => ({ kind: 'unavailable', message: t('voice.errors.unavailable') })

function minutesText(seconds: number): string {
    const minutes = Math.max(1, Math.ceil(seconds / 60))
    return t('voice.errors.minutes', { count: minutes })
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
            message: t('voice.errors.dailyLimit'),
        }
    }
    return {
        kind: 'rate-limited',
        message: t('voice.errors.rateLimited', { time: minutesText(seconds) }),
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
        throw new VoiceServiceError(unavailable())
    }

    let response: Response
    try {
        // Zalogowany: backend wydaje razem z adresem jednorazowy token sesji agenta (userToken).
        // Agent odsyła go w nagłówku X-Agent-Session – tożsamość ustala backend, nie model.
        const token = getApiToken()
        response = await fetch(apiUrl('/api/elevenlabs/signed-url'), {
            headers: {
                Accept: 'application/json',
                ...languageHeaders(),
                ...(token ? { Authorization: `Bearer ${token}` } : {}),
            },
            cache: 'no-store',
        })
    } catch {
        throw new VoiceServiceError({
            kind: 'network',
            message: t('voice.errors.network'),
        })
    }

    if (response.status === 429) throw new VoiceServiceError(await rateLimitError(response))
    if (response.status === 502 || response.status === 503 || response.status === 504) {
        throw new VoiceServiceError(unavailable())
    }
    if (!response.ok) {
        throw new VoiceServiceError({ kind: 'unavailable', message: t('voice.errors.startFailed') })
    }

    const body = (await response.json().catch(() => null)) as { signedUrl?: unknown; userToken?: unknown } | null
    if (!body || typeof body.signedUrl !== 'string' || !body.signedUrl.startsWith('wss://')) {
        throw new VoiceServiceError({ kind: 'unavailable', message: t('voice.errors.startFailed') })
    }
    return { signedUrl: body.signedUrl, userToken: typeof body.userToken === 'string' ? body.userToken : '' }
}
