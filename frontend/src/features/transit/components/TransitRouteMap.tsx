import { Fragment, useMemo } from 'react'
import { CircleMarker, Polyline, Tooltip } from 'react-leaflet'

import BaseMap from '../../../components/map/BaseMap'
import type { MapPoint } from '../../../components/map/types'
import { decodePolyline } from '../polyline'
import { hhmm, lineLabel } from '../transitPlan'
import type { PlannedRoute } from '../transitTypes'

type TransitRouteMapProps = {
    routes: PlannedRoute[]
    className?: string
}

// Kolory: pieszo – szara przerywana, tramwaj / autobus / pociąg – kolory linii z legendy
const MODE_COLORS: Record<string, string> = {
    TRAM: '#c8102e',
    BUS: '#1d4ed8',
    RAIL: '#047857',
    FERRY: '#0e7490',
}

function legPoints(leg: PlannedRoute['itinerary']['legs'][number]): [number, number][] {
    const decoded = decodePolyline(leg.geometry)
    return decoded.length > 1 ? decoded : [[leg.fromLat, leg.fromLon], [leg.toLat, leg.toLon]]
}

// Mapa tras komunikacji: odcinki piesze i przejazdy, przesiadki (kropki) oraz start i cele.
// Uzupełnienie listy kroków w planie – wszystkie informacje z mapy są też w tekście.
function TransitRouteMap({ routes, className }: TransitRouteMapProps) {
    const points = useMemo<MapPoint[]>(
        () =>
            routes.flatMap((route) =>
                route.itinerary.legs.flatMap((leg) => legPoints(leg).map(([lat, lng]) => ({ lat, lng })))
            ),
        [routes]
    )
    const legsCount = routes.reduce((sum, route) => sum + route.itinerary.legs.length, 0)

    return (
        <BaseMap
            ariaLabel={`Mapa dojazdów komunikacją: ${routes.length} tras, ${legsCount} odcinków. Kroki są na liście planu.`}
            points={points}
            className={className}
        >
            {routes.map((route, routeIndex) => (
                <Fragment key={routeIndex}>
                    {route.itinerary.legs.map((leg, legIndex) => {
                        const walking = leg.mode === 'WALK'
                        return (
                            <Polyline
                                key={legIndex}
                                positions={legPoints(leg)}
                                pathOptions={{
                                    color: walking ? '#6b7280' : (MODE_COLORS[leg.mode] ?? '#7c3aed'),
                                    weight: walking ? 4 : 6,
                                    dashArray: walking ? '6 8' : undefined,
                                    opacity: 0.9,
                                }}
                            >
                                <Tooltip sticky>
                                    {lineLabel(leg)} · {hhmm(leg.start)}–{hhmm(leg.end)} · {leg.fromName} → {leg.toName}
                                </Tooltip>
                            </Polyline>
                        )
                    })}
                    {route.itinerary.legs
                        .filter((leg) => leg.mode !== 'WALK')
                        .map((leg, i) => (
                            <CircleMarker key={`stop-${i}`} center={[leg.fromLat, leg.fromLon]} radius={5}
                                pathOptions={{ color: '#111827', fillColor: 'white', fillOpacity: 1, weight: 2 }}>
                                <Tooltip>{leg.fromName} – {lineLabel(leg)} o {hhmm(leg.start)}</Tooltip>
                            </CircleMarker>
                        ))}
                    <CircleMarker center={[route.to.lat, route.to.lon]} radius={8}
                        pathOptions={{ color: '#065f46', fillColor: '#10b981', fillOpacity: 1, weight: 2 }}>
                        <Tooltip>{route.to.label} – na miejscu {hhmm(route.itinerary.arrival)}</Tooltip>
                    </CircleMarker>
                </Fragment>
            ))}
            {routes[0] && (
                <CircleMarker center={[routes[0].from.lat, routes[0].from.lon]} radius={8}
                    pathOptions={{ color: '#1e3a8a', fillColor: '#3b82f6', fillOpacity: 1, weight: 2 }}>
                    <Tooltip>Start: {routes[0].from.label}</Tooltip>
                </CircleMarker>
            )}
        </BaseMap>
    )
}

export default TransitRouteMap
