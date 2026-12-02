import { CalendarDays } from 'lucide-react'

import { formatCost, summarizeCost } from '../planEditing'
import { groupGuestPlan, removeFromGuestPlan, useGuestPlan } from '../guestPlan'
import PlanTimeline from './PlanTimeline'
import { useTranslation } from 'react-i18next'

// Panel planu dnia gościa – po lewej stronie rozmowy z agentem (tylko dla niezalogowanych).
// Plan żyje w tej przeglądarce; agent dodaje/usuwa wydarzenia narzędziami klienta, więc panel odświeża się od razu.
function GuestPlanPanel() {
    const { t } = useTranslation()
    const entries = useGuestPlan()
    const days = groupGuestPlan(entries)

    return (
        <aside className="ui-card guest-plan-panel" aria-label={t('guestPlan.title')}>
            <header className="guest-plan-header">
                <CalendarDays size={20} aria-hidden="true" />
                <h2>{t('guestPlan.title')}</h2>
            </header>

            {days.length === 0 ? (
                <p className="guest-plan-empty">{t('guestPlan.empty')}</p>
            ) : (
                days.map((day) => (
                    <section key={day.dateKey} className="guest-plan-day" aria-label={day.label}>
                        <h3>{day.label}</h3>
                        <p className="muted">
                            {t('guestPlan.summary', { count: day.items.length, cost: formatCost(summarizeCost(day.items)) })}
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

            <p className="muted guest-plan-note">{t('guestPlan.note')}</p>
        </aside>
    )
}

export default GuestPlanPanel
