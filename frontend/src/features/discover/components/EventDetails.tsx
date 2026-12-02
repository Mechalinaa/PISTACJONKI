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

type EventDetailsProps = {
    event: Event
    match: EventMatch | null // null = tryb „Odkrywaj wszystko”
    isGroup: boolean
    isSaved: boolean
    onToggleSave: (id: string) => void
    onClose: () => void
    planB?: boolean // zakładka Plan B: zapis do Planu B zamiast Planu dnia
}

const NO_DATA = 'brak danych'

// true / false / null → Tak / Nie / brak danych (null NIE oznacza „nie”)
function yesNo(value: boolean | null): string {
    if (value === null) return NO_DATA
    return value ? 'Tak' : 'Nie'
}

const ACCESSIBILITY_LABELS = {
    wheelchair: 'Dostępne dla wózków',
    elevator: 'Winda',
    accessibleToilet: 'Toaleta dostosowana',
    inductionLoop: 'Pętla indukcyjna',
    stepFree: 'Bez progów',
    signLanguage: 'Tłumaczenie na PJM',
} as const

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
    // Zamknięcie klawiszem Escape
    useEffect(() => {
        const handleKey = (e: KeyboardEvent) => {
            if (e.key === 'Escape') onClose()
        }
        document.addEventListener('keydown', handleKey)
        return () => document.removeEventListener('keydown', handleKey)
    }, [onClose])

    const time = formatEventTime(event)
    const accessibilityKeys = Object.keys(ACCESSIBILITY_LABELS) as (keyof typeof ACCESSIBILITY_LABELS)[]
    const knownAccessibility = accessibilityKeys.filter((key) => event.accessibility[key] !== null)

    return (
        <div className="discover-modal-overlay" onClick={onClose}>
            <div
                className="discover-modal"
                role="dialog"
                aria-modal="true"
                aria-labelledby="event-details-title"
                onClick={(e) => e.stopPropagation()}
            >
                <button type="button" className="discover-modal-close" onClick={onClose} aria-label="Zamknij">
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
                                    Nie można potwierdzić w danych wydarzenia: {match.unconfirmedNeeds.join(', ')}.
                                    Sprawdź u organizatora.
                                </p>
                            )}
                        </>
                    )}

                    <div className="discover-modal-actions">
                        <a className="submit-button" href={event.url} target="_blank" rel="noreferrer">
                            Strona wydarzenia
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
                                Zapisy / bilety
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
                                {isSaved ? 'W Planie B' : 'Dodaj do Planu B'}
                            </button>
                        )}

                        <GoingButton eventId={event.id} />
                    </div>

                    <div className="discover-detail-sections">
                        <section>
                            <h3>
                                <CalendarDays size={16} />
                                Kiedy
                            </h3>
                            <dl>
                                <DetailRow label="Data">{formatEventDate(event)}</DetailRow>
                                <DetailRow label="Godzina">{time ?? NO_DATA}</DetailRow>
                                {!event.timeKnown && (event.raw.dateText || event.raw.timeText) && (
                                    <DetailRow label="Źródło podaje">
                                        {[event.raw.dateText, event.raw.timeText].filter(Boolean).join(', ')}
                                    </DetailRow>
                                )}
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <MapPin size={16} />
                                Gdzie
                            </h3>
                            <dl>
                                <DetailRow label="Miejsce">{event.venue.name}</DetailRow>
                                <DetailRow label="Adres">{event.venue.address ?? NO_DATA}</DetailRow>
                                <DetailRow label="Dzielnica">{event.venue.district ?? NO_DATA}</DetailRow>
                                {event.isOnline === true && <DetailRow label="Online">Tak</DetailRow>}
                                <DetailRow label="W pomieszczeniu">{yesNo(event.indoor)}</DetailRow>
                                {hasCoordinates(event) && (
                                    <DetailRow label="Mapa">
                                        <a
                                            href={`https://www.openstreetmap.org/?mlat=${event.venue.lat}&mlon=${event.venue.lng}#map=17/${event.venue.lat}/${event.venue.lng}`}
                                            target="_blank"
                                            rel="noreferrer"
                                        >
                                            Otwórz w OpenStreetMap
                                        </a>
                                    </DetailRow>
                                )}
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <Ticket size={16} />
                                Cena i zapisy
                            </h3>
                            <dl>
                                <DetailRow label="Cena">{formatPrice(event.price)}</DetailRow>
                                {event.price.raw !== null && (
                                    <DetailRow label="Źródło podaje">{event.price.raw}</DetailRow>
                                )}
                                <DetailRow label="Zapisy wymagane">{yesNo(event.registrationRequired)}</DetailRow>
                            </dl>
                        </section>

                        <section>
                            <h3>
                                <Users size={16} />
                                Dla kogo
                            </h3>
                            <dl>
                                <DetailRow label="Odbiorcy">
                                    {event.audience.groups.length > 0
                                        ? event.audience.groups.map(getAudienceLabel).join(', ')
                                        : NO_DATA}
                                </DetailRow>
                                {event.audience.ageMin !== null && (
                                    <DetailRow label="Wiek od">{event.audience.ageMin} lat</DetailRow>
                                )}
                                <DetailRow label="Język">
                                    {event.languages.length > 0
                                        ? event.languages.map(getLanguageLabel).join(', ')
                                        : NO_DATA}
                                </DetailRow>
                                {/* Pokazujemy tylko pola, które źródło podaje (nie-null) */}
                                {knownAccessibility.length > 0 && (
                                    <DetailRow label="Dostępność">
                                        {knownAccessibility
                                            .map((key) => `${ACCESSIBILITY_LABELS[key]}: ${yesNo(event.accessibility[key])}`)
                                            .join(' · ')}
                                    </DetailRow>
                                )}
                                {knownAccessibility.length === 0 && event.accessibility.raw === null && (
                                    <DetailRow label="Dostępność">{NO_DATA}</DetailRow>
                                )}
                                {event.accessibility.raw !== null && (
                                    <DetailRow label={knownAccessibility.length > 0 ? 'Opis dostępności' : 'Dostępność'}>
                                        {event.accessibility.raw}
                                    </DetailRow>
                                )}
                            </dl>
                        </section>
                    </div>

                    {event.description !== null && (
                        <section className="discover-description">
                            <h3>Opis</h3>
                            <p>{event.description}</p>
                        </section>
                    )}

                    <p className="discover-source">
                        Źródło: {event.source.name}
                        {event.organizer !== null && ` · Organizator: ${event.organizer}`}
                    </p>
                </div>
            </div>
        </div>
    )
}

export default EventDetails
