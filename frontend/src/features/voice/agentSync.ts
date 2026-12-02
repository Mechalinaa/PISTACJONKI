// Synchronizacja po działaniach agenta. Agent zapisuje „Wybieram się” i plany dnia w backendzie
// (webhooki), a otwarta strona o tym nie wie – backend nie wysyła powiadomień. Dlatego w trakcie
// rozmowy i po jej zakończeniu ogłaszamy „dane mogły się zmienić”, a „Mój dzień” i „Zaplanuj”
// pobierają stan z backendu (jedyne źródło prawdy).

const CHANGED_EVENT = 'smartapp:agent-data-changed'

export function notifyAgentDataChanged() {
    window.dispatchEvent(new Event(CHANGED_EVENT))
}

export function onAgentDataChanged(handler: () => void): () => void {
    window.addEventListener(CHANGED_EVENT, handler)
    return () => window.removeEventListener(CHANGED_EVENT, handler)
}
