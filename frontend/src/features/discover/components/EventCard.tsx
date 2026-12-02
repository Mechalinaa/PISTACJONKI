import {
    Bookmark,
    BookmarkCheck,
    CalendarDays,
    ChevronRight,
    CircleAlert,
    ClipboardCheck,
    Clock3,
    MapPin,
    Navigation,
    Sparkles,
    Ticket,
    Umbrella,
} from 'lucide-react'

import type { Event } from '../types/event'
import type { EventMatch } from '../utils/matching'
import { describeEventMatch } from '../utils/matching'
import {
    formatEventDate,
    formatEventTime,
    formatPrice,
    getCategoryLabel,
    isMultiDay,
} from '../utils/eventUtils'
import EventImage from './EventImage'
import GoingButton from '../../myday/components/GoingButton'
import { useTranslation } from 'react-i18next'

type EventCardProps = {
    event: Event
    match: EventMatch | null // null = tryb „Odkrywaj wszystko” (bez personalizacji)
    isGroup: boolean
    isSaved: boolean
    onToggleSave: (id: string) => void
    onOpenDetails: (event: Event) => void
    planB?: boolean // zakładka Plan B: plakietka INDOOR i przycisk „Dodaj do Planu B”
}

function EventCard({ event, match, isGroup, isSaved, onToggleSave, onOpenDetails, planB = false }: EventCardProps) {
    const { t } = useTranslation()
    const time = formatEventTime(event)
    const saveLabel = planB
        ? isSaved
            ? t('myDay.removePlanB')
            : t('events.addPlanB')
        : isSaved
          ? t('events.unsave')
          : t('events.save')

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
                    aria-label={saveLabel}
                    title={saveLabel}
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
                            {isMultiDay(event) ? t('events.multiDayTimeUnknown') : t('plan.timeUnknown')}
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

                    {typeof event.distanceKm === 'number' && (
                        <li>
                            <Navigation size={15} />
                            {t('events.distanceFromYou', { km: event.distanceKm.toFixed(1) })}
                        </li>
                    )}
                </ul>

                <div className="discover-event-tags">
                    {/* Plan B: wyjaśnienie, dlaczego wydarzenie jest propozycją na deszcz (indoor ze źródła/słownika miejsc) */}
                    {planB && event.indoor === true && (
                        <span className="discover-tag">
                            <Umbrella size={13} />
                            {t('events.indoorBadge')}
                        </span>
                    )}

                    {event.price.isFree === true ? (
                        <span className="discover-tag free">
                            <Ticket size={13} />
                            {t('events.freeEntry')}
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
                            {t('events.registrationRequired')}
                        </span>
                    )}

                    {event.registrationRequired === false && (
                        <span className="discover-tag">
                            <ClipboardCheck size={13} />
                            {t('events.noRegistration')}
                        </span>
                    )}
                </div>

                {match && (
                    <>
                        <p className="discover-match is-match">
                            <Sparkles size={14} />
                            {describeEventMatch(match, isGroup)}
                        </p>
                        {match.unconfirmedNeeds.length > 0 && (
                            <p className="discover-match unconfirmed">
                                <CircleAlert size={14} />
                                {t('events.unconfirmedNeeds', { list: match.unconfirmedNeeds.join(', ') })}
                            </p>
                        )}
                    </>
                )}

                <GoingButton eventId={event.id} />

                <button
                    type="button"
                    className="discover-details-button"
                    onClick={() => onOpenDetails(event)}
                >
                    {t('events.seeDetails')}
                    <ChevronRight size={16} />
                </button>
            </div>
        </article>
    )
}

export default EventCard
