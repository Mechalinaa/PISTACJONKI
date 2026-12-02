import { Marker, Polyline, Popup, Tooltip } from 'react-leaflet'

import type { MapPlan, MapPoint } from './types'
import { pinIcon } from './mapIcons'
import { describeLeg, stopPoint, stopTime } from './mapUtils'
import { StartMarker } from './EventsLayer'
import { useTranslation } from 'react-i18next'

// Plan dnia: punkt startu, ponumerowane przystanki i linie proste między nimi.
// Linie to tylko kolejność – NIE trasa dojazdu (ta jest pod linkiem mapsUrl).
// Przystanek bez lat/lng pomijamy na mapie (zostaje na liście planu).
export function PlanLayer({ plan, large }: { plan: MapPlan; large: boolean }) {
    const { t } = useTranslation()
    const pointFor = (order: number): MapPoint | null => {
        if (order === 0) return plan.start ? { lat: plan.start.lat, lng: plan.start.lng } : null
        const stop = plan.stops.find((candidate) => candidate.order === order)
        return stop ? stopPoint(stop) : null
    }
    const legTo = (order: number) => plan.legs.find((leg) => leg.toOrder === order) ?? null

    return (
        <>
            {plan.legs.map((leg) => {
                const from = pointFor(leg.fromOrder)
                const to = pointFor(leg.toOrder)
                if (!from || !to) return null
                return (
                    <Polyline
                        key={`leg-${leg.fromOrder}-${leg.toOrder}`}
                        positions={[
                            [from.lat, from.lng],
                            [to.lat, to.lng],
                        ]}
                        pathOptions={{
                            color: '#861B12',
                            weight: large ? 6 : 4,
                            opacity: 0.85,
                            dashArray: leg.mode === 'walk' ? '2 10' : '10 8',
                            lineCap: 'round',
                        }}
                    >
                        <Tooltip sticky>
                            {t('map.straightLineTooltip', { leg: describeLeg(leg) })}
                        </Tooltip>
                    </Polyline>
                )
            })}

            {plan.start && <StartMarker point={plan.start} large={large} caption={t('map.start')} />}

            {plan.stops.map((stop) => {
                const point = stopPoint(stop)
                if (!point) return null
                const leg = legTo(stop.order)
                const time = stopTime(stop)
                const title = `${stop.order}. ${stop.title}${time ? `, ${time}` : ''}`
                return (
                    <Marker
                        key={`stop-${stop.order}-${stop.eventId ?? stop.title}`}
                        position={[point.lat, point.lng]}
                        icon={pinIcon('event', String(stop.order), large)}
                        title={title}
                        alt={title}
                        zIndexOffset={100}
                    >
                        <Popup maxWidth={320} minWidth={220} autoPanPaddingTopLeft={[56, 12]} className="gm-popup">
                            <p className="gm-popup-place">
                                <span className="gm-popup-badge gm-popup-badge--event">{stop.order}</span>
                                {stop.title}
                            </p>
                            <ul className="gm-popup-events">
                                <li className="gm-popup-event">
                                    {time && <span>{t('map.hours', { time })}</span>}
                                    {leg && (
                                        <span>
                                            {leg.fromOrder === 0 ? t('map.travelFromStart') : t('map.travelFromStop', { order: leg.fromOrder })}:{' '}
                                            {describeLeg(leg)}
                                        </span>
                                    )}
                                    <span className="gm-popup-actions">
                                        {leg?.mapsUrl && (
                                            <a href={leg.mapsUrl} target="_blank" rel="noreferrer">
                                                {t('map.route')}
                                            </a>
                                        )}
                                        {stop.url && (
                                            <a href={stop.url} target="_blank" rel="noreferrer">
                                                {t('events.eventPage')}
                                            </a>
                                        )}
                                    </span>
                                </li>
                            </ul>
                        </Popup>
                    </Marker>
                )
            })}
        </>
    )
}
