// Otwieranie panelu asystenta głosowego z dowolnego miejsca aplikacji (np. karta na stronie głównej).
// Lekki moduł bez SDK ElevenLabs – VoiceAssistant nasłuchuje zdarzenia i otwiera panel boczny.

const OPEN_EVENT = 'smartapp:open-voice-assistant'

// Dzień, który użytkownik planuje w zakładce „Zaplanuj” – trafia do agenta jako zmienna plan_date
let planDate: string | null = null

export function openVoiceAssistant(options: { planDate?: string } = {}) {
    planDate = options.planDate ?? null
    window.dispatchEvent(new Event(OPEN_EVENT))
}

export function currentPlanDate(): string | null {
    return planDate
}

export function onOpenVoiceAssistant(handler: () => void): () => void {
    window.addEventListener(OPEN_EVENT, handler)
    return () => window.removeEventListener(OPEN_EVENT, handler)
}
