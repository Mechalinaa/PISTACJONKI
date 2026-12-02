import { CalendarCheck, CalendarPlus, Loader2 } from 'lucide-react'

import { useMyDay } from '../useMyDay'
import { addToGuestPlan, removeFromGuestPlan, useGuestPlan } from '../../dayplans/guestPlan'
import type { Event } from '../../discover/types/event'
import { useTranslation } from 'react-i18next'
import '../myday.css'

type GoingButtonProps = {
    eventId: string
    compact?: boolean // mniejszy wariant (lista „Mój dzień”)
    // Tylko w rozmowie z agentem: gość dodaje wydarzenie do lokalnego planu dnia (panel po lewej)
    // zamiast iść do logowania. Zalogowany – bez zmian (konto).
    guestEvent?: Event
}

// Gość nie ma listy „Mój dzień” – przycisk prowadzi do logowania (ta sama strona co „Zaloguj się”)
function openLogin() {
    window.history.pushState(null, '', '/logowanie')
    window.dispatchEvent(new PopStateEvent('popstate'))
}

// „Wybieram się” – przełącznik zapisywany w backendzie (ten sam co narzędzia agenta).
// Stan zmienia się dopiero po potwierdzeniu z serwera.
function GoingButton({ eventId, compact = false, guestEvent }: GoingButtonProps) {
    const { t } = useTranslation()
    const { isLoggedIn, isGoing, isPending, toggleGoing } = useMyDay()
    const guestPlan = useGuestPlan()

    if (!isLoggedIn && guestEvent) {
        const inPlan = guestPlan.some((entry) => entry.eventId === eventId)
        return (
            <button
                type="button"
                className={`going-button ${inPlan ? 'going' : ''} ${compact ? 'compact' : ''}`}
                onClick={() => (inPlan ? removeFromGuestPlan(eventId) : addToGuestPlan(guestEvent))}
                aria-pressed={inPlan}
                title={inPlan ? t('going.guestRemoveHint') : t('going.guestAddHint')}
            >
                {inPlan ? <CalendarCheck size={16} aria-hidden="true" /> : <CalendarPlus size={16} aria-hidden="true" />}
                {inPlan ? t('going.goingChecked') : t('going.going')}
            </button>
        )
    }
    const going = isGoing(eventId)
    const pending = isPending(eventId)

    if (!isLoggedIn) {
        return (
            <button type="button" className={`going-button ${compact ? 'compact' : ''}`} onClick={openLogin}
                    title={t('going.loginHint')}>
                <CalendarPlus size={16} aria-hidden="true" />
                {t('going.going')}
            </button>
        )
    }

    return (
        <button
            type="button"
            className={`going-button ${going ? 'going' : ''} ${compact ? 'compact' : ''}`}
            onClick={() => void toggleGoing(eventId)}
            aria-pressed={going}
            disabled={pending}
            title={going ? t('going.cancelHint') : t('going.addHint')}
        >
            {pending ? (
                <Loader2 size={16} className="going-spin" aria-hidden="true" />
            ) : going ? (
                <CalendarCheck size={16} aria-hidden="true" />
            ) : (
                <CalendarPlus size={16} aria-hidden="true" />
            )}
            {going ? t('going.goingChecked') : t('going.going')}
        </button>
    )
}

export default GoingButton
