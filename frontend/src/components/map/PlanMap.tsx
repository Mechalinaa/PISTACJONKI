import { useMemo, useState } from 'react'

import type { Event } from '../../features/discover/types/event'
import BaseMap from './BaseMap'
import { EventsLayer } from './EventsLayer'
import { PlanLayer } from './PlanLayer'
import type { MapPlan, MapPoint } from './types'
import { groupEventsByPlace, planPoints } from './mapUtils'
import { useLargeMarkers } from './useLargeMarkers'
import { useTranslation } from 'react-i18next'

export type PlanMapProps = {
    // Plan dnia w kształcie mapPayload / VoicePlan: { start, stops[], legs[], rainVariant? }.
    // null = brak planu (np. w rozmowie są dopiero propozycje wydarzeń).
    plan: MapPlan | null
    // Dodatkowe wydarzenia (np. propozycje z rozmowy) – pinezki z literami A, B, C…
    events?: Event[]
    onOpenDetails?: (event: Event) => void
    ariaLabel?: string
    largeMarkers?: boolean // domyślnie wg trybu dostępności aplikacji
    className?: string // 'gm-map--compact' = niższa mapa (panel głosowy)
}

// Mapa planu dnia. Lista planu (godziny, dojazdy, linki) musi być obok – mapa jej nie zastępuje.
function PlanMap({ plan, events = [], onOpenDetails, ariaLabel, largeMarkers, className }: PlanMapProps) {
    const { t } = useTranslation()
    const large = useLargeMarkers(largeMarkers)
    const [showRain, setShowRain] = useState(false)

    const suggestions = useMemo(() => groupEventsByPlace(events).places, [events])
    const rainPlaces = useMemo(() => groupEventsByPlace(plan?.rainVariant ?? []).places, [plan])
    const rainVisible = showRain && rainPlaces.length > 0

    const points = useMemo<MapPoint[]>(() => {
        const result = planPoints(plan)
        for (const place of suggestions) result.push({ lat: place.lat, lng: place.lng })
        if (rainVisible) for (const place of rainPlaces) result.push({ lat: place.lat, lng: place.lng })
        return result
    }, [plan, suggestions, rainPlaces, rainVisible])

    const stopsTotal = plan?.stops.length ?? 0
    const stopsOnMap = plan ? plan.stops.filter((stop) => stop.lat !== null && stop.lng !== null).length : 0
    const label =
        ariaLabel ??
        (plan
            ? t('map.planAria', { onMap: stopsOnMap, total: stopsTotal })
            : t('map.suggestionsAria'))

    return (
        <div className="gm-plan-map">
            <BaseMap ariaLabel={label} points={points} className={className}>
                {plan && <PlanLayer plan={plan} large={large} />}
                <EventsLayer
                    places={suggestions}
                    onOpenDetails={onOpenDetails}
                    large={large}
                    variant="suggestion"
                    labels="letter"
                />
                {rainVisible && (
                    <EventsLayer places={rainPlaces} onOpenDetails={onOpenDetails} large={large} variant="rain" labels="rain" />
                )}
            </BaseMap>

            <div className="gm-caption gm-legend">
                {plan && (
                    <span>
                        <span className="gm-legend-line" aria-hidden="true" /> {t('map.straightLineLegend')}
                    </span>
                )}
                {plan && stopsOnMap < stopsTotal && (
                    <span>{t('map.withoutLocation', { count: stopsTotal - stopsOnMap })}</span>
                )}
                {suggestions.length > 0 && <span>{t('map.conversationEvents')}</span>}
                {rainPlaces.length > 0 && (
                    <label className="gm-rain-toggle">
                        <input type="checkbox" checked={showRain} onChange={(e) => setShowRain(e.target.checked)} />
                        {t('map.showRainVariant', { count: rainPlaces.length })}
                    </label>
                )}
            </div>
        </div>
    )
}

export default PlanMap
