import { useEffect } from 'react'
import type { ReactNode } from 'react'
import {
    Bookmark,
    BookmarkCheck,
    CalendarDays,
    ExternalLink,
    MapPin,
    Sparkles,
    Ticket,
    Users,
    X,
} from 'lucide-react'

import type { Event } from '../types/event'
import type { EventMatch } from '../utils/matching'
import { describeEventMatch } from '../utils/matching'
import {
    formatEventDate,
    formatEventTime,
    formatPrice,
    getAudienceLabel,
    getCategoryLabel,
    getLanguageLabel,
    hasCoordinates,
} from '../utils/eventUtils'
import EventImage from './EventImage'
import GoingButton from '../../myday/components/GoingButton'
import { useTranslation } from 'react-i18next'
import { i18n } from '../../../i18n'

type EventDetailsProps = {
    event: Event
    match: EventMatch | null // null = tryb „Odkrywaj wszystko”
    isGroup: boolean
    isSaved: boolean
    onToggleSave: (id: string) => void
    onClose: () => void
    planB?: boolean // zakładka Plan B: zapis do Planu B zamiast Planu dnia
}


// true / false / null → Tak / Nie / brak danych (null NIE oznacza „nie”)
function yesNo(value: boolean | null): string {
    if (value === null) return i18n.t('common.noData')
    return value ? i18n.t('common.yes') : i18n.t('common.no')
}

// Pola dostępności z EVENT_SCHEMA.md; nazwy w języku interfejsu: details.accessibility.*
const ACCESSIBILITY_KEYS = ['wheelchair', 'elevator', 'accessibleToilet', 'inductionLoop', 'stepFree', 'signLanguage'] as const

// Jeden wiersz „etykieta – wartość”
function DetailRow({ label, children }: { label: string; children: ReactNode }) {
    return (
        <div className="discover-detail-row">
            <dt>{label}</dt>
            <dd>{children}</dd>
        </div>
    )
}

// Okno ze szczegółami wydarzenia
function EventDetails({ event, match, isGroup, isSaved, onToggleSave, onClose, planB = false }: EventDetailsProps) {
    const { t } = useTranslation()
    // Zamknięcie klawiszem Escape
    useEffect(() => {
        const handleKey = (e: KeyboardEvent) => {
            if (e.key === 'Escape') onClose()
        }
        document.addEventListener('keydown', handleKey)
        return () => document.removeEventListener('keydown', handleKey)
    }, [onClose])

    const time = formatEventTime(event)
    const NO_DATA = t('common.noData')
    const knownAccessibility = ACCESSIBILITY_KEYS.filter((key) => event.accessibility[key] !== null)

    return (
        <div className="discover-modal-overlay" onClick={onClose}>
            <div
                className="discover-modal"
                role="dialog"
                aria-modal="true"
                aria-labelledby="event-details-title"
                onClick={(e) => e.stopPropagation()}
            >
                <button type="button" className="discover-modal-close" onClick={onClose} aria-label={t('common.close')}>
                    <X size={20} />
                </button>

                <div className="discover-modal-image">
                    <EventImage imageUrl={event.imageUrl} category={event.category} />
                </div>

                <div className="discover-modal-content">
                    <span className="eyebrow">{getCategoryLabel(event.category).toUpperCase()}</span>
                    <h2 id="event-details-title">{event.title}</h2>

                    {match && (
                        <>
                            <p className="discover-match is-match">
                                <Sparkles size={14} />
                                {describeEventMatch(match, isGroup)}
                            </p>
                            {match.unconfirmedNeeds.length > 0 && (
                                <p className="discover-match unconfirmed">
                                    {t('details.unconfirmed', { list: match.unconfirmedNeeds.join(', ') })}
                                </p>
                            )}
                        </>
                    )}

                    <div className="discover-modal-actions">
                        <a className="submit-button" href={event.url} target="_blank" rel="noreferrer">
                            {t('events.eventPage')}
                            <ExternalLink size={16} />
                        </a>

                        {event.bookingUrl !== null && (
                            <a
                                className="discover-outline-button"
                                href={event.bookingUrl}
                                target="_blank"
                                rel="noreferrer"
                            >
                                <Ticket size={16} />
                                {t('details.booking')}
                            </a>
                        )}

                        {/* „Zapisz” usunięte ze szczegółów – zostaje „Wybieram się”. W Planie B przycisk dodaje do Planu B. */}
                        {planB && (
                            <button
                                type="button"
                                className={`discover-outline-button ${isSaved ? 'active' : ''}`}
                                onClick={() => onToggleSave(event.id)}
                                aria-pressed={isSaved}
                            >
                                {isSaved ? <BookmarkCheck size={16} /> : <Bookmark size={16} />}
                                {isSaved ? t('details.inPlanB') : t('events.addPlanB')}
                            </button>
                        )}

                        <GoingButton eventId={event.id} />
                    </div>

                    <div className="discover-detail-sections">
                        <section>
                            <h3>
                                <CalendarDays size={16} />
                                {t('details.when')}
                            </h3>
                            <dl>
                                <DetailRow label={t('details.date')}>{formatEventDate(event)}</DetailRow>
                                <DetailRow label={t('filters.time')}>{time ?? NO_DATA}</DetailRow>
                                {!event.timeKnown && (event.raw.dateText || event.raw.timeText) && (
                                    <DetailRow label={t('details.sourceSays')}>
                                        {[event.raw.dateText, event.raw.timeText].filter(Boolean).join(', ')}
                                    </DetailRow>
                                )}
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <MapPin size={16} />
                                {t('details.where')}
                            </h3>
                            <dl>
                                <DetailRow label={t('details.venue')}>{event.venue.name}</DetailRow>
                                <DetailRow label={t('details.address')}>{event.venue.address ?? NO_DATA}</DetailRow>
                                <DetailRow label={t('details.district')}>{event.venue.district ?? NO_DATA}</DetailRow>
                                {event.isOnline === true && <DetailRow label={t('details.online')}>{t('common.yes')}</DetailRow>}
                                <DetailRow label={t('details.indoor')}>{yesNo(event.indoor)}</DetailRow>
                                {hasCoordinates(event) && (
                                    <DetailRow label={t('pages.map')}>
                                        <a
                                            href={`https://www.openstreetmap.org/?mlat=${event.venue.lat}&mlon=${event.venue.lng}#map=17/${event.venue.lat}/${event.venue.lng}`}
                                            target="_blank"
                                            rel="noreferrer"
                                        >
                                            {t('details.openOsm')}
                                        </a>
                                    </DetailRow>
                                )}
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <Ticket size={16} />
                                {t('details.priceAndRegistration')}
                            </h3>
                            <dl>
                                <DetailRow label={t('filters.price')}>{formatPrice(event.price)}</DetailRow>
                                {event.price.raw !== null && (
                                    <DetailRow label={t('details.sourceSays')}>{event.price.raw}</DetailRow>
                                )}
                                <DetailRow label={t('events.registrationRequired')}>{yesNo(event.registrationRequired)}</DetailRow>
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <Users size={16} />
                                {t('filters.forWhom')}
                            </h3>
                            <dl>
                                <DetailRow label={t('details.audience')}>
                                    {event.audience.groups.length > 0
                                        ? event.audience.groups.map(getAudienceLabel).join(', ')
                                        : NO_DATA}
                                </DetailRow>
                                {event.audience.ageMin !== null && (
                                    <DetailRow label={t('details.ageFrom')}>{t('details.ageValue', { count: event.audience.ageMin })}</DetailRow>
                                )}
                                <DetailRow label={t('details.language')}>
                                    {event.languages.length > 0
                                        ? event.languages.map(getLanguageLabel).join(', ')
                                        : NO_DATA}
                                </DetailRow>
                                {/* Pokazujemy tylko pola, które źródło podaje (nie-null) */}
                                {knownAccessibility.length > 0 && (
                                    <DetailRow label={t('nav.accessibility')}>
                                        {knownAccessibility
                                            .map((key) => `${t(`details.accessibility.${key}`)}: ${yesNo(event.accessibility[key])}`)
                                            .join(' · ')}
                                    </DetailRow>
                                )}
                                {knownAccessibility.length === 0 && event.accessibility.raw === null && (
                                    <DetailRow label={t('nav.accessibility')}>{NO_DATA}</DetailRow>
                                )}
                                {event.accessibility.raw !== null && (
                                    <DetailRow label={knownAccessibility.length > 0 ? t('details.accessibilityDescription') : t('nav.accessibility')}>
                                        {event.accessibility.raw}
                                    </DetailRow>
                                )}
                            </dl>
                        </section>
                    </div>

                    {event.description !== null && (
                        <section className="discover-description">
                            <h3>{t('details.description')}</h3>
                            <p>{event.description}</p>
                        </section>
                    )}

                    <p className="discover-source">
                        {t('events.source', { name: event.source.name })}
                        {event.organizer !== null && ` · ${t('details.organizer', { name: event.organizer })}`}
                    </p>
                </div>
            </div>
        </div>
    )
}

export default EventDetails
