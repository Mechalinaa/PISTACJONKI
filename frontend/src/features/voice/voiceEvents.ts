// Otwieranie panelu asystenta głosowego z dowolnego miejsca aplikacji (np. karta na stronie głównej).
// Lekki moduł bez SDK ElevenLabs – VoiceAssistant nasłuchuje zdarzenia i otwiera panel boczny.

const OPEN_EVENT = 'smartapp:open-voice-assistant'

export function openVoiceAssistant() {
    window.dispatchEvent(new Event(OPEN_EVENT))
}

export function onOpenVoiceAssistant(handler: () => void): () => void {
    window.addEventListener(OPEN_EVENT, handler)
    return () => window.removeEventListener(OPEN_EVENT, handler)
}
