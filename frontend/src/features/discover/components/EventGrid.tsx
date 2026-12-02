import type { Event } from '../types/event'
import type { EventMatch } from '../utils/matching'
import EventCard from './EventCard'
import { useTranslation } from 'react-i18next'

type EventGridProps = {
    events: Event[]
    matches: Map<string, EventMatch> | null // tryb „Dopasuj do mnie”: dlaczego zaproponowano
    isGroup: boolean
    isSaved: (id: string) => boolean
    onToggleSave: (id: string) => void
    onOpenDetails: (event: Event) => void
    planB?: boolean // zakładka Plan B (plakietka INDOOR, etykiety przycisku zapisu)
}

// Responsywna siatka kart wydarzeń
function EventGrid({ events, matches, isGroup, isSaved, onToggleSave, onOpenDetails, planB }: EventGridProps) {
    return (
        <div className="discover-grid">
            {events.map((event) => (
                <EventCard
                    key={event.id}
                    event={event}
                    match={matches?.get(event.id) ?? null}
                    isGroup={isGroup}
                    isSaved={isSaved(event.id)}
                    onToggleSave={onToggleSave}
                    onOpenDetails={onOpenDetails}
                    planB={planB}
                />
            ))}
        </div>
    )
}

// Szkielet kart pokazywany podczas ładowania
export function EventGridSkeleton() {
    const { t } = useTranslation()
    return (
        <div className="discover-grid" aria-busy="true" aria-label={t('events.loading')}>
            {[1, 2, 3].map((item) => (
                <div key={item} className="discover-event-card discover-skeleton">
                    <div className="discover-event-image" />
                    <div className="discover-event-body">
                        <span />
                        <span />
                        <span />
                    </div>
                </div>
            ))}
        </div>
    )
}

export default EventGrid
