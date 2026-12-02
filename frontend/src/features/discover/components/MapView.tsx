import { lazy, Suspense } from 'react'

import type { Event } from '../types/event'
import type { MapStartPoint } from '../../../components/map/types'

// Leaflet wczytujemy dopiero po przełączeniu na widok mapy
const EventsMap = lazy(() => import('../../../components/map/EventsMap'))

type MapViewProps = {
    events: Event[]
    onOpenDetails: (event: Event) => void
    // Punkt startu z formularza (lokalizacja urządzenia albo dzielnica) – null = nie podano
    origin?: MapStartPoint | null
    // Uproszczona mapa dla gościa: duże pinezki, kontrolki i teksty
    large?: boolean
}

// WIDOK MAPY: pinezki tylko dla wydarzeń z prawdziwymi współrzędnymi.
// Wydarzenia bez lokalizacji są na liście obok – nie wymyślamy ich położenia.
function MapView({ events, onOpenDetails, origin = null, large = false }: MapViewProps) {
    return (
        <div className="discover-map-view">
            <Suspense fallback={<div className="discover-map-loading" role="status">Wczytuję mapę…</div>}>
                <EventsMap
                    events={events}
                    onOpenDetails={onOpenDetails}
                    origin={origin}
                    originCaption="Punkt startu"
                    largeMarkers={large || undefined}
                    className={large ? 'gm-large' : undefined}
                />
            </Suspense>
        </div>
    )
}

export default MapView
