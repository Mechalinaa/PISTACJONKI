import { useEffect, useRef } from 'react'
import type { ReactNode, Ref } from 'react'
import { MapContainer, TileLayer, useMap } from 'react-leaflet'
import type { Map as LeafletMap } from 'leaflet'

import 'leaflet/dist/leaflet.css'
import './map.css'

import type { MapPoint } from './types'
import { DEFAULT_ZOOM, GDANSK_CENTER, OSM_ATTRIBUTION, OSM_TILE_URL, prefersReducedMotion } from './mapUtils'

// Pinezki wystają w górę od punktu – więcej miejsca u góry
const BOUNDS_PADDING = { paddingTopLeft: [30, 60] as [number, number], paddingBottomRight: [30, 20] as [number, number] }

// Dopasowuje widok do punktów, gdy ich zestaw się zmieni (nie przy każdym renderze).
// Pierwsze dopasowanie bez animacji, kolejne płynne (chyba że użytkownik ogranicza ruch).
function FitView({ points }: { points: MapPoint[] }) {
    const map = useMap()
    const firstFit = useRef(true)
    const signature = points.map((point) => `${point.lat.toFixed(6)},${point.lng.toFixed(6)}`).join('|')

    useEffect(() => {
        const animate = !firstFit.current && !prefersReducedMotion()
        firstFit.current = false
        const latLngs = signature ? signature.split('|').map((pair) => pair.split(',').map(Number) as [number, number]) : []

        if (latLngs.length === 0) {
            map.setView(GDANSK_CENTER, DEFAULT_ZOOM, { animate })
        } else if (latLngs.length === 1) {
            if (animate) map.flyTo(latLngs[0], 15, { duration: 0.8 })
            else map.setView(latLngs[0], 15, { animate: false })
        } else if (animate) {
            map.flyToBounds(latLngs, { ...BOUNDS_PADDING, maxZoom: 16, duration: 0.8 })
        } else {
            map.fitBounds(latLngs, { ...BOUNDS_PADDING, maxZoom: 16, animate: false })
        }
    }, [map, signature])

    return null
}

// Kontener zmienia rozmiar (panel głosowy, obrót telefonu) → Leaflet musi przeliczyć kafelki
function ResizeWatcher() {
    const map = useMap()
    useEffect(() => {
        const container = map.getContainer()
        if (typeof ResizeObserver === 'undefined') return
        const observer = new ResizeObserver(() => map.invalidateSize())
        observer.observe(container)
        return () => observer.disconnect()
    }, [map])
    return null
}

export type BaseMapProps = {
    ariaLabel: string // opis mapy dla czytników ekranu
    points: MapPoint[] // punkty, do których dopasowujemy widok (puste = Gdańsk)
    children?: ReactNode // warstwy: EventsLayer, PlanLayer, …
    className?: string // np. 'gm-map--compact' w panelu głosowym
    mapRef?: Ref<LeafletMap> // dostęp do instancji Leafleta (np. przybliżenie po kliknięciu na liście)
}

// Wspólna podstawa map: kafelki OpenStreetMap z atrybucją, dopasowanie widoku, region z aria-label.
// Mapa jest uzupełnieniem – każda informacja z mapy jest też na liście obok.
function BaseMap({ ariaLabel, points, children, className, mapRef }: BaseMapProps) {
    return (
        <div className={`gm-map ${className ?? ''}`} role="region" aria-label={ariaLabel}>
            <MapContainer
                ref={mapRef}
                className="gm-map-canvas"
                center={GDANSK_CENTER}
                zoom={DEFAULT_ZOOM}
                scrollWheelZoom={false}
            >
                <TileLayer url={OSM_TILE_URL} attribution={OSM_ATTRIBUTION} maxZoom={19} />
                <FitView points={points} />
                <ResizeWatcher />
                {children}
            </MapContainer>
        </div>
    )
}

export default BaseMap
