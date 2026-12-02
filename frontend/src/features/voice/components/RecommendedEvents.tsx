import { CalendarDays, CircleAlert, Loader2, MapPin, RefreshCw, Ticket } from 'lucide-react'

import EventImage from '../../discover/components/EventImage'
import GoingButton from '../../myday/components/GoingButton'
import { formatEventDate, formatEventTime, formatPrice, getCategoryLabel } from '../../discover/utils/eventUtils'
import type { Event } from '../../discover/types/event'
import type { VoiceRecommendation } from '../types/voice'
import { useTranslation } from 'react-i18next'

// Karta wydarzenia w rozmowie (display_recommended_events). Cała karta jest jednym przyciskiem
// otwierającym istniejące szczegóły (EventDetails). Pokazujemy tylko pola, które mają wartość.
function RecommendedEventCard({ event, onOpen }: { event: Event; onOpen: (event: Event) => void }) {
    const { t } = useTranslation()
    const time = formatEventTime(event)
    const date = [formatEventDate(event), time].filter(Boolean).join(', ')
    const place = [event.venue.name, event.venue.district].filter(Boolean).join(' · ')
    const formattedPrice = formatPrice(event.price)
    const price = formattedPrice === t('price.noData') ? null : formattedPrice
    const category = event.category ? getCategoryLabel(event.category) : null

    return (
        <li className="voice-rec-card">
            <button type="button" onClick={() => onOpen(event)} aria-label={t('voice.recs.showDetails', { title: event.title })}>
                <span className="voice-rec-image">
                    <EventImage imageUrl={event.imageUrl} category={event.category} />
                    {category && <span className="voice-rec-category">{category}</span>}
                </span>
                <span className="voice-rec-body">
                    <strong>{event.title}</strong>
                    {date && (
                        <span>
                            <CalendarDays size={16} aria-hidden="true" />
                            {date}
                        </span>
                    )}
                    {place && (
                        <span>
                            <MapPin size={16} aria-hidden="true" />
                            {place}
                        </span>
                    )}
                    {price && (
                        <span>
                            <Ticket size={16} aria-hidden="true" />
                            {price}
                        </span>
                    )}
                </span>
            </button>
            <GoingButton eventId={event.id} compact guestEvent={event} />
        </li>
    )
}

type RecommendedEventsProps = {
    recommendation: VoiceRecommendation
    onOpen: (event: Event) => void
    onRetry: (id: string) => void
}

// Jeden blok rekomendacji w historii rozmowy: ładowanie, błąd, brak wyników albo przewijana lista kart.
function RecommendedEvents({ recommendation, onOpen, onRetry }: RecommendedEventsProps) {
    const { t } = useTranslation()
    const { status, events, missingIds } = recommendation

    if (status === 'loading') {
        return (
            <p className="voice-rec-state" role="status">
                <Loader2 size={18} className="voice-spin" aria-hidden="true" />
                {t('voice.recs.loading')}
            </p>
        )
    }

    if (status === 'invalid' || status === 'empty') {
        return (
            <p className="voice-rec-state" role="status">
                <CircleAlert size={18} aria-hidden="true" />
                {t('voice.recs.notFound')}
            </p>
        )
    }

    if (status === 'error') {
        return (
            <div className="voice-rec-state error" role="alert">
                <CircleAlert size={18} aria-hidden="true" />
                <span>{t('voice.recs.failed')}</span>
                <button type="button" onClick={() => onRetry(recommendation.id)}>
                    <RefreshCw size={16} aria-hidden="true" />
                    {t('common.retry')}
                </button>
            </div>
        )
    }

    return (
        <section className="voice-recs" aria-label={t('voice.recs.aria', { count: events.length })}>
            <ul className="voice-rec-list">
                {events.map((event) => (
                    <RecommendedEventCard key={event.id} event={event} onOpen={onOpen} />
                ))}
            </ul>
            {missingIds.length > 0 && (
                <p className="voice-rec-note">
                    {t('voice.recs.missing', { count: missingIds.length })}
                </p>
            )}
        </section>
    )
}

export default RecommendedEvents
