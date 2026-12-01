import {
    Bookmark,
    BookmarkCheck,
    CalendarDays,
    ChevronRight,
    ClipboardCheck,
    Clock3,
    MapPin,
    Navigation,
    Sparkles,
    Ticket,
} from 'lucide-react'

import type { Event, SearchProfile } from '../types/event'
import {
    describeMatch,
    formatEventDate,
    formatEventTime,
    formatPrice,
    getCategoryLabel,
    getMatchInfo,
} from '../utils/eventUtils'
import EventImage from './EventImage'

type EventCardProps = {
    event: Event
    profile: SearchProfile
    isSaved: boolean
    onToggleSave: (id: string) => void
    onOpenDetails: (event: Event) => void
}

function EventCard({ event, profile, isSaved, onToggleSave, onOpenDetails }: EventCardProps) {
    const time = formatEventTime(event)
    const isMatch = getMatchInfo(event, profile).isMatch

    return (
        <article className="discover-event-card">
            <div className="discover-event-image">
                <EventImage imageUrl={event.imageUrl} category={event.category} />

                <span className="discover-category-badge">{getCategoryLabel(event.category)}</span>

                <button
                    type="button"
                    className={`discover-save-button ${isSaved ? 'saved' : ''}`}
                    onClick={() => onToggleSave(event.id)}
                    aria-pressed={isSaved}
                    aria-label={isSaved ? 'Usuń z zapisanych' : 'Zapisz wydarzenie'}
                    title={isSaved ? 'Usuń z zapisanych' : 'Zapisz wydarzenie'}
                >
                    {isSaved ? <BookmarkCheck size={18} /> : <Bookmark size={18} />}
                </button>
            </div>

            <div className="discover-event-body">
                <h3>
                    <button type="button" onClick={() => onOpenDetails(event)}>
                        {event.title}
                    </button>
                </h3>

                <ul className="discover-event-meta">
                    <li>
                        <CalendarDays size={15} />
                        {formatEventDate(event)}
                    </li>

                    {/* Godzinę pokazujemy tylko, gdy źródło ją podaje */}
                    {time !== null ? (
                        <li>
                            <Clock3 size={15} />
                            {time}
                        </li>
                    ) : (
                        <li className="discover-unknown">
                            <Clock3 size={15} />
                            Godzina: brak danych
                        </li>
                    )}

                    <li>
                        <MapPin size={15} />
                        <span>
                            {event.venue.name}
                            {event.venue.district !== null && (
                                <span className="discover-district"> · {event.venue.district}</span>
                            )}
                        </span>
                    </li>

                    {event.distanceKm !== undefined && (
                        <li>
                            <Navigation size={15} />
                            {event.distanceKm.toFixed(1)} km od Ciebie
                        </li>
                    )}
                </ul>

                <div className="discover-event-tags">
                    {event.price.isFree === true ? (
                        <span className="discover-tag free">
                            <Ticket size={13} />
                            Bezpłatny wstęp
                        </span>
                    ) : (
                        <span className="discover-tag">
                            <Ticket size={13} />
                            {formatPrice(event.price)}
                        </span>
                    )}

                    {event.registrationRequired === true && (
                        <span className="discover-tag warning">
                            <ClipboardCheck size={13} />
                            Wymagane zapisy
                        </span>
                    )}

                    {event.registrationRequired === false && (
                        <span className="discover-tag">
                            <ClipboardCheck size={13} />
                            Bez zapisów
                        </span>
                    )}
                </div>

                <p className={`discover-match ${isMatch ? 'is-match' : ''}`}>
                    <Sparkles size={14} />
                    {describeMatch(event, profile)}
                </p>

                <button
                    type="button"
                    className="discover-details-button"
                    onClick={() => onOpenDetails(event)}
                >
                    Zobacz szczegóły
                    <ChevronRight size={16} />
                </button>
            </div>
        </article>
    )
}

export default EventCard
