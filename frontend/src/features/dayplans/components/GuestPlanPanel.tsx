import { CalendarDays } from 'lucide-react'

import { formatCost, summarizeCost } from '../planEditing'
import {
    clearGuestTransit,
    groupGuestPlan,
    removeFromGuestPlan,
    useGuestPlan,
    useGuestTransit,
} from '../guestPlan'
import TransitPanel from '../../transit/components/TransitPanel'
import { applyGuestTransit } from '../../transit/guestTransit'
import { parseRoute } from '../../transit/transitPlan'
import type { PlannedRoute } from '../../transit/transitTypes'
import PlanTimeline from './PlanTimeline'


// Panel planu dnia gościa – po lewej stronie rozmowy z agentem (tylko dla niezalogowanych).
// Plan żyje w tej przeglądarce; agent dodaje/usuwa wydarzenia narzędziami klienta, więc panel odświeża się od razu.
function GuestPlanPanel() {
    const entries = useGuestPlan()
    const transit = useGuestTransit()
    const days = groupGuestPlan(entries, transit)

    return (
        <aside className="ui-card guest-plan-panel" aria-label="Twój plan dnia">
            <header className="guest-plan-header">
                <CalendarDays size={20} aria-hidden="true" />
                <h2>Twój plan dnia</h2>
            </header>

            {days.length === 0 ? (
                <p className="guest-plan-empty">Plan dnia jest pusty</p>
            ) : (
                days.map((day) => (
                    <section key={day.dateKey} className="guest-plan-day" aria-label={day.label}>
                        <h3>{day.label}</h3>
                        <p className="muted">
                            aktywności: {day.items.length} · koszt: {formatCost(summarizeCost(day.items))}
                        </p>
                        <TransitPanel
                            active={day.transit !== null}
                            stale={day.transit === null && transit[day.dateKey] !== undefined}
                            routes={(day.transit?.items ?? []).map((item) => parseRoute(item.route)).filter((r): r is PlannedRoute => r !== null)}
                            warnings={day.transit?.warnings ?? []}
                            onApply={async (origin, bufferMinutes) => {
                                await applyGuestTransit(day, origin, bufferMinutes)
                            }}
                            onClear={async () => clearGuestTransit(day.dateKey)}
                        />
                        <PlanTimeline
                            items={day.items}
                            onRemove={(index) => {
                                const item = day.items[index]
                                if (item.type === 'TRANSIT') clearGuestTransit(day.dateKey)
                                else if (item.eventId) removeFromGuestPlan(item.eventId)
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
