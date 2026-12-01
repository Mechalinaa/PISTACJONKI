import type { Event, SearchProfile } from '../types/event'
import EventCard from './EventCard'

type EventGridProps = {
    events: Event[]
    profile: SearchProfile
    isSaved: (id: string) => boolean
    onToggleSave: (id: string) => void
    onOpenDetails: (event: Event) => void
}

// Responsywna siatka kart wydarzeń
function EventGrid({ events, profile, isSaved, onToggleSave, onOpenDetails }: EventGridProps) {
    return (
        <div className="discover-grid">
            {events.map((event) => (
                <EventCard
                    key={event.id}
                    event={event}
                    profile={profile}
                    isSaved={isSaved(event.id)}
                    onToggleSave={onToggleSave}
                    onOpenDetails={onOpenDetails}
                />
            ))}
        </div>
    )
}

// Szkielet kart pokazywany podczas ładowania
export function EventGridSkeleton() {
    return (
        <div className="discover-grid" aria-busy="true" aria-label="Ładowanie wydarzeń">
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
