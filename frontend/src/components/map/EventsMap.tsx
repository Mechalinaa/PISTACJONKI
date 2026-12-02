import { useMemo, useRef } from 'react'
import type { Map as LeafletMap, Marker as LeafletMarker } from 'leaflet'
import { MapPin, MapPinOff } from 'lucide-react'

import type { Event } from '../../features/discover/types/event'
import { formatEventDate, formatEventTime } from '../../features/discover/utils/eventUtils'
import BaseMap from './BaseMap'
import { EventsLayer, StartMarker } from './EventsLayer'
import type { MapPoint, MapStartPoint } from './types'
import { groupEventsByPlace, placeLabel } from './mapUtils'
import type { PlaceLabels } from './mapUtils'
import { useLargeMarkers } from './useLargeMarkers'
import { useTranslation } from 'react-i18next'


export type EventsMapProps = {
    events: Event[]
    // Otwiera szczegóły (przycisk „Szczegóły” w dymku i na liście). Brak → tylko link do źródła.
    onOpenDetails?: (event: Event) => void
    // Punkt startu użytkownika (lokalizacja/dzielnica) – osobna pinezka „S”. Nie zgadujemy go.
    origin?: MapStartPoint | null
    originCaption?: string // podpis pinezki startu, domyślnie „Punkt startu”
    ariaLabel?: string
    // Lista obok mapy (pełnoprawna alternatywa dla czytników ekranu i klawiatury). Domyślnie true;
    // wyłączaj tylko tam, gdzie te same wydarzenia są już na liście obok.
    showList?: boolean
    labels?: PlaceLabels
    largeMarkers?: boolean // domyślnie wg trybu dostępności aplikacji
    className?: string
}

// Mapa wydarzeń: pinezka na miejsce (wydarzenia o tych samych współrzędnych w jednym dymku),
// a obok lista z tymi samymi numerami i osobno „bez lokalizacji” – bez zgadywanej pozycji.
function EventsMap({
    events,
    onOpenDetails,
    origin = null,
    originCaption,
    ariaLabel,
    showList = true,
    labels = 'number',
    largeMarkers,
    className,
}: EventsMapProps) {
    const { t } = useTranslation()
    const large = useLargeMarkers(largeMarkers)
    const mapRef = useRef<LeafletMap>(null)
    const markers = useRef(new Map<string, LeafletMarker>())
    const regionRef = useRef<HTMLDivElement>(null)

    const { places, withoutLocation } = useMemo(() => groupEventsByPlace(events), [events])
    const located = events.length - withoutLocation.length

    const points = useMemo<MapPoint[]>(() => {
        const result: MapPoint[] = places.map(({ lat, lng }) => ({ lat, lng }))
        if (origin) result.push({ lat: origin.lat, lng: origin.lng })
        return result
    }, [places, origin])

    const registerMarker = (key: string, marker: LeafletMarker | null) => {
        if (marker) markers.current.set(key, marker)
        else markers.current.delete(key)
    }

    // „Pokaż na mapie” z listy: przybliż i otwórz dymek
    const focusPlace = (key: string) => {
        const map = mapRef.current
        const marker = markers.current.get(key)
        if (!map || !marker) return
        map.setView(marker.getLatLng(), Math.max(map.getZoom(), 16), { animate: false })
        marker.openPopup()
        regionRef.current?.scrollIntoView({ block: 'nearest' })
    }

    const label =
        ariaLabel ??
        t('map.eventsAria', { events: t('events.count', { count: located }), places: t('map.places', { count: places.length }) }) +
            (withoutLocation.length > 0 ? t('map.eventsAriaMissing', { count: withoutLocation.length }) : '')

    return (
        <div className={`gm-layout ${showList ? '' : 'gm-layout--single'} ${className ?? ''}`}>
            <div ref={regionRef} className="gm-map-column">
                <BaseMap ariaLabel={label} points={points} mapRef={mapRef}>
                    {origin && <StartMarker point={origin} large={large} caption={originCaption} />}
                    <EventsLayer
                        places={places}
                        onOpenDetails={onOpenDetails}
                        large={large}
                        labels={labels}
                        registerMarker={registerMarker}
                    />
                </BaseMap>
                <p className="gm-caption">
                    {t('map.onMapOf', { located, total: t('events.count', { count: events.length }) })}
                    {withoutLocation.length > 0 && ` · ${t('map.withoutLocationShort', { count: withoutLocation.length })}`}
                    {origin && ` · ${t('map.startLegend')}`}
                </p>
            </div>

            {showList && (
                <div className="gm-side">
                    {places.length > 0 && (
                        <ol className="gm-list" aria-label={t('nav.hints.map')}>
                            {places.map((place) => {
                                const placeText = placeLabel(place, labels)
                                return (
                                    <li key={place.key} className="gm-list-place">
                                        <span className="gm-list-badge" aria-hidden="true">
                                            {placeText}
                                        </span>
                                        <div className="gm-list-body">
                                            <span className="gm-list-venue">{place.venueName}</span>
                                            <ul>
                                                {place.events.map((event) => {
                                                    const time = formatEventTime(event)
                                                    return (
                                                        <li key={event.id}>
                                                            {onOpenDetails ? (
                                                                <button type="button" onClick={() => onOpenDetails(event)}>
                                                                    {event.title}
                                                                </button>
                                                            ) : (
                                                                <a href={event.url} target="_blank" rel="noreferrer">
                                                                    {event.title}
                                                                </a>
                                                            )}
                                                            <span>
                                                                {formatEventDate(event)}
                                                                {time ? `, ${time}` : ''}
                                                            </span>
                                                        </li>
                                                    )
                                                })}
                                            </ul>
                                        </div>
                                        <button
                                            type="button"
                                            className="gm-list-locate"
                                            onClick={() => focusPlace(place.key)}
                                            aria-label={t('map.showOnMapAria', { label: placeText, venue: place.venueName })}
                                            title={t('map.showOnMap')}
                                        >
                                            <MapPin size={16} />
                                        </button>
                                    </li>
                                )
                            })}
                        </ol>
                    )}

                    {withoutLocation.length > 0 && (
                        <section className="gm-missing" aria-label={t('map.withoutLocationAria')}>
                            <h4>
                                <MapPinOff size={16} />
                                {t('map.withoutLocationTitle', { count: withoutLocation.length })}
                            </h4>
                            <p>{t('map.withoutLocationText')}</p>
                            <ul>
                                {withoutLocation.map((event) => {
                                    const time = formatEventTime(event)
                                    return (
                                        <li key={event.id}>
                                            {onOpenDetails ? (
                                                <button type="button" onClick={() => onOpenDetails(event)}>
                                                    {event.title}
                                                </button>
                                            ) : (
                                                <a href={event.url} target="_blank" rel="noreferrer">
                                                    {event.title}
                                                </a>
                                            )}
                                            <span>
                                                {event.venue.name} · {formatEventDate(event)}
                                                {time ? `, ${time}` : ''}
                                            </span>
                                        </li>
                                    )
                                })}
                            </ul>
                        </section>
                    )}
                </div>
            )}
        </div>
    )
}

export default EventsMap
