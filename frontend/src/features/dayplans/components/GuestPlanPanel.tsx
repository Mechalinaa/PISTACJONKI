import { CalendarDays } from 'lucide-react'

import { formatCost, summarizeCost } from '../planEditing'
import { groupGuestPlan, removeFromGuestPlan, useGuestPlan } from '../guestPlan'
import PlanTimeline from './PlanTimeline'

// Panel planu dnia gościa – po lewej stronie rozmowy z agentem (tylko dla niezalogowanych).
// Plan żyje w tej przeglądarce; agent dodaje/usuwa wydarzenia narzędziami klienta, więc panel odświeża się od razu.
function GuestPlanPanel() {
    const entries = useGuestPlan()
    const days = groupGuestPlan(entries)

    return (
        <aside className="ui-card guest-plan-panel" aria-label="Twój plan dnia">
            <header className="guest-plan-header">
                <CalendarDays size={20} aria-hidden="true" />
                <h2>Twój plan dnia</h2>
            </header>

            {days.length === 0 ? (
                <p className="muted">
                    Plan jest pusty. Kliknij „Wybieram się” na karcie wydarzenia albo powiedz agentowi, na co chcesz iść.
                </p>
            ) : (
                days.map((day) => (
                    <section key={day.dateKey} className="guest-plan-day" aria-label={day.label}>
                        <h3>{day.label}</h3>
                        <p className="muted">
                            aktywności: {day.items.length} · koszt: {formatCost(summarizeCost(day.items))}
                        </p>
                        <PlanTimeline
                            items={day.items}
                            onRemove={(index) => {
                                const eventId = day.items[index].eventId
                                if (eventId) removeFromGuestPlan(eventId)
                            }}
                        />
                    </section>
                ))
            )}

            <p className="muted guest-plan-note">Plan jest zapisany tylko w tej przeglądarce. Załóż konto, żeby mieć go wszędzie.</p>
        </aside>
    )
}

export default GuestPlanPanel
