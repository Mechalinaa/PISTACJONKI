import { useEffect, useRef, useState } from 'react'
import type { ComponentType } from 'react'

import SideDrawer from '../../../components/SideDrawer'
import { onOpenVoiceAssistant } from '../voiceEvents'
import type { VoiceSessionProps } from './VoiceSession'
import { useTranslation } from 'react-i18next'
import '../voice.css'

// Asystent głosowy dostępny na każdej stronie (także dla gościa – endpoint signed-url jest publiczny).
//
// Ten komponent odpowiada tylko za otwieranie/zamykanie panelu bocznego.
// Rozmowę (SDK ElevenLabs) obsługuje VoiceSession – jest duży, więc wczytujemy go przy pierwszym kliknięciu.
// Zamknięcie panelu kończy rozmowę (VoiceSession reaguje na open=false).
function VoiceAssistant() {
    const { t } = useTranslation()
    const [Session, setSession] = useState<ComponentType<VoiceSessionProps> | null>(null)
    const [open, setOpen] = useState(false)
    const [loading, setLoading] = useState(false)
    const [loadFailed, setLoadFailed] = useState(false)

    const openPanel = () => {
        if (Session) {
            setOpen(true)
            return
        }
        if (loading) return
        setLoading(true)
        setLoadFailed(false)
        import('./VoiceSession')
            .then((module) => {
                setSession(() => module.default)
                setOpen(true)
            })
            .catch(() => setLoadFailed(true))
            .finally(() => setLoading(false))
    }

    const closePanel = () => setOpen(false)

    // Otwarcie z innego miejsca aplikacji (np. karta „Porozmawiaj z asystentem” na stronie głównej)
    const openPanelRef = useRef(openPanel)
    useEffect(() => {
        openPanelRef.current = openPanel
    })
    useEffect(() => onOpenVoiceAssistant(() => openPanelRef.current()), [])

    return (
        <>
            {loadFailed && (
                <p className="voice-fab-error" role="alert">
                    {t('voice.loadFailed')}
                </p>
            )}
            {/* Panel otwierają przyciski „Porozmawiaj z agentem” (openVoiceAssistant) – osobnego przycisku tu nie ma */}
            {loading && (
                <p className="visually-hidden" role="status">
                    {t('voice.loadingAgent')}
                </p>
            )}

            {Session && (
                <SideDrawer open={open} onClose={closePanel} labelledBy="voice-drawer-title" className="voice-drawer">
                    <Session open={open} onClose={closePanel} />
                </SideDrawer>
            )}
        </>
    )
}

export default VoiceAssistant
