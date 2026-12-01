import { useState } from 'react'
import type { ComponentType } from 'react'
import { Loader2, Mic } from 'lucide-react'

import '../voice.css'

// Asystent głosowy dostępny na każdej stronie (także dla gościa – endpoint signed-url jest publiczny).
//
// SDK ElevenLabs jest duże, więc do pierwszego kliknięcia pokazujemy tylko przycisk,
// a moduł rozmowy (VoiceSession) wczytujemy dynamicznie. Raz wczytany zostaje zamontowany,
// dzięki czemu rozmowa trwa także po zwinięciu panelu i zmianie strony.
function VoiceAssistant() {
    const [Session, setSession] = useState<ComponentType | null>(null)
    const [loading, setLoading] = useState(false)
    const [loadFailed, setLoadFailed] = useState(false)

    const open = () => {
        if (loading) return
        setLoading(true)
        setLoadFailed(false)
        import('./VoiceSession')
            .then((module) => setSession(() => module.default))
            .catch(() => setLoadFailed(true))
            .finally(() => setLoading(false))
    }

    if (Session) return <Session />

    return (
        <>
            {loadFailed && (
                <p className="voice-fab-error" role="alert">
                    Nie udało się wczytać asystenta. Sprawdź połączenie i spróbuj ponownie.
                </p>
            )}
            <button
                type="button"
                className="voice-fab"
                onClick={open}
                disabled={loading}
                aria-label="Porozmawiaj z asystentem głosowym"
            >
                {loading ? <Loader2 size={22} className="voice-spin" /> : <Mic size={22} />}
                <span>{loading ? 'Wczytuję…' : 'Zapytaj głosem'}</span>
            </button>
        </>
    )
}

export default VoiceAssistant
