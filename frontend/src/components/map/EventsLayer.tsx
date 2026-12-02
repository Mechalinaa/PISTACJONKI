import { Marker, Popup } from 'react-leaflet'
import type { Marker as LeafletMarker } from 'leaflet'

import type { Event } from '../../features/discover/types/event'
import { formatEventDate, formatEventTime, formatPrice } from '../../features/discover/utils/eventUtils'
import type { EventPlace, MapStartPoint } from './types'
import type { PinVariant } from './mapIcons'
import { pinIcon } from './mapIcons'
import { formatDistance, placeLabel } from './mapUtils'
import type { PlaceLabels } from './mapUtils'
import { useTranslation } from 'react-i18next'

function EventPopupEntry({ event, onOpenDetails }: { event: Event; onOpenDetails?: (event: Event) => void }) {
    const { t } = useTranslation()
    // timeKnown === false → bez godziny (formatEventTime zwraca wtedy null)
    const time = formatEventTime(event)
    return (
        <li className="gm-popup-event">
            <strong>{event.title}</strong>
            <span>
                {formatEventDate(event)}
                {time ? `, ${time}` : ''}
            </span>
            <span>{formatPrice(event.price)}</span>
            {typeof event.distanceKm === 'number' && <span>{t('map.fromStart', { distance: formatDistance(event.distanceKm) })}</span>}
            <span className="gm-popup-actions">
                {onOpenDetails && (
                    <button type="button" className="gm-popup-button" onClick={() => onOpenDetails(event)}>
                        {t('events.details')}
                    </button>
                )}
                <a href={event.url} target="_blank" rel="noreferrer">
                    {t('events.source', { name: event.source.name })}
                </a>
            </span>
        </li>
    )
}

export type EventsLayerProps = {
    places: EventPlace[] // z groupEventsByPlace
    onOpenDetails?: (event: Event) => void
    large: boolean
    variant?: Extract<PinVariant, 'event' | 'suggestion' | 'rain'>
    labels?: PlaceLabels // litery, gdy numery zajmuje plan dnia
    registerMarker?: (key: string, marker: LeafletMarker | null) => void
}

// Pinezka na miejsce; kilka wydarzeń w tym samym miejscu = jedna pinezka z listą w dymku
export function EventsLayer({
    places,
    onOpenDetails,
    large,
    variant = 'event',
    labels = 'number',
    registerMarker,
}: EventsLayerProps) {
    const { t } = useTranslation()
    return (
        <>
            {places.map((place) => {
                const label = placeLabel(place, labels)
                const count = place.events.length
                const title =
                    count > 1
                        ? `${label}. ${place.venueName}: ${t('events.count', { count })}`
                        : `${label}. ${place.events[0].title}`
                return (
                    <Marker
                        key={place.key}
                        position={[place.lat, place.lng]}
                        icon={pinIcon(variant, label, large, count)}
                        title={title}
                        alt={title}
                        ref={registerMarker ? (marker) => registerMarker(place.key, marker) : undefined}
                    >
                        <Popup maxWidth={320} minWidth={220} autoPanPaddingTopLeft={[56, 12]} className="gm-popup">
                            <p className="gm-popup-place">
                                <span className={`gm-popup-badge gm-popup-badge--${variant}`}>{label}</span>
                                {place.venueName}
                                {count > 1 && ` · ${t('events.count', { count })}`}
                            </p>
                            <ul className="gm-popup-events">
                                {place.events.map((event) => (
                                    <EventPopupEntry key={event.id} event={event} onOpenDetails={onOpenDetails} />
                                ))}
                            </ul>
                        </Popup>
                    </Marker>
                )
            })}
        </>
    )
}

// Punkt startu (lokalizacja urządzenia, dzielnica albo start planu) – inna pinezka niż wydarzenia
export function StartMarker({ point, large, caption }: { point: MapStartPoint; large: boolean; caption?: string }) {
    const { t } = useTranslation()
    const text = `${caption ?? t('map.startPoint')}${point.label ? `: ${point.label}` : ''}`
    return (
        <Marker position={[point.lat, point.lng]} icon={pinIcon('start', 'S', large)} title={text} alt={text} zIndexOffset={-100}>
            <Popup className="gm-popup">
                <p className="gm-popup-place">
                    <span className="gm-popup-badge gm-popup-badge--start">S</span>
                    {text}
                </p>
            </Popup>
        </Marker>
    )
}
