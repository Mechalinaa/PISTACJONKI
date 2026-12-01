import { ExternalLink, Map as MapIcon, MapPin } from 'lucide-react'

import type { Event } from '../types/event'
import { formatEventDate, hasCoordinates } from '../utils/eventUtils'

type MapViewProps = {
    events: Event[]
    onOpenDetails: (event: Event) => void
}

// WIDOK MAPY – wersja przygotowawcza.
// W projekcie nie ma jeszcze biblioteki mapowej (np. Leaflet), więc pokazujemy
// tylko wydarzenia, które MAJĄ prawdziwe współrzędne. Nie wymyślamy lokalizacji.
function MapView({ events, onOpenDetails }: MapViewProps) {
    const withCoordinates = events.filter(hasCoordinates)
    const withoutCoordinates = events.length - withCoordinates.length

    return (
        <div className="discover-map">
            <div className="discover-map-placeholder">
                <div className="empty-icon">
                    <MapIcon size={26} />
                </div>
                <h3>Mapa interaktywna już wkrótce</h3>
                <p>
                    Na mapie pokażemy {withCoordinates.length} z {events.length} wydarzeń – tylko te,
                    dla których znamy dokładne położenie.
                    {withoutCoordinates > 0 && ` Bez współrzędnych (pomijamy): ${withoutCoordinates}.`}
                </p>
            </div>

            {withCoordinates.length > 0 && (
                <ul className="discover-map-list">
                    {withCoordinates.map((event) => (
                        <li key={event.id}>
                            <MapPin size={16} />
                            <div>
                                <button type="button" onClick={() => onOpenDetails(event)}>
                                    {event.title}
                                </button>
                                <span>
                                    {event.venue.name} · {formatEventDate(event)}
                                </span>
                            </div>
                            <a
                                href={`https://www.openstreetmap.org/?mlat=${event.venue.lat}&mlon=${event.venue.lng}#map=17/${event.venue.lat}/${event.venue.lng}`}
                                target="_blank"
                                rel="noreferrer"
                                aria-label={`Pokaż „${event.title}” w OpenStreetMap`}
                            >
                                <ExternalLink size={15} />
                            </a>
                        </li>
                    ))}
                </ul>
            )}
        </div>
    )
}

export default MapView
