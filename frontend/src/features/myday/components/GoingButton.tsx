import { CalendarCheck, CalendarPlus, Loader2 } from 'lucide-react'

import { useMyDay } from '../useMyDay'
import '../myday.css'

type GoingButtonProps = {
    eventId: string
    compact?: boolean // mniejszy wariant (lista „Mój dzień”)
}

// Gość nie ma listy „Mój dzień” – przycisk prowadzi do logowania (ta sama strona co „Zaloguj się”)
function openLogin() {
    window.history.pushState(null, '', '/logowanie')
    window.dispatchEvent(new PopStateEvent('popstate'))
}

// „Wybieram się” – przełącznik zapisywany w backendzie (ten sam co narzędzia agenta).
// Stan zmienia się dopiero po potwierdzeniu z serwera.
function GoingButton({ eventId, compact = false }: GoingButtonProps) {
    const { isLoggedIn, isGoing, isPending, toggleGoing } = useMyDay()
    const going = isGoing(eventId)
    const pending = isPending(eventId)

    if (!isLoggedIn) {
        return (
            <button type="button" className={`going-button ${compact ? 'compact' : ''}`} onClick={openLogin}
                    title="Zaloguj się, aby dodawać wydarzenia do „Mój dzień”">
                <CalendarPlus size={16} aria-hidden="true" />
                Wybieram się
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
            title={going ? 'Kliknij, aby zrezygnować' : 'Dodaj do zakładki „Mój dzień”'}
        >
            {pending ? (
                <Loader2 size={16} className="going-spin" aria-hidden="true" />
            ) : going ? (
                <CalendarCheck size={16} aria-hidden="true" />
            ) : (
                <CalendarPlus size={16} aria-hidden="true" />
            )}
            {going ? 'Wybieram się ✓' : 'Wybieram się'}
        </button>
    )
}

export default GoingButton
