import { useState } from 'react'
import { LocateFixed, RotateCcw } from 'lucide-react'

import type { ExtraFilters, UserCoordinates } from '../types/event'
import { AUDIENCE_LABELS, LANGUAGE_LABELS } from '../utils/eventUtils'

type EventFiltersProps = {
    filters: ExtraFilters
    onChange: (filters: ExtraFilters) => void
    onReset: () => void
    budget: number
    coordinates: UserCoordinates | null
    onCoordinatesChange: (coordinates: UserCoordinates | null) => void
}

const RADIUS_OPTIONS = [1, 3, 5, 10, 20]

// Panel dodatkowych filtrów. Każdy filtr odpowiada parametrowi GET /api/events.
function EventFilters({
    filters,
    onChange,
    onReset,
    budget,
    coordinates,
    onCoordinatesChange,
}: EventFiltersProps) {
    const [locationStatus, setLocationStatus] = useState('')

    // Zmienia jeden filtr
    const update = <K extends keyof ExtraFilters>(field: K, value: ExtraFilters[K]) => {
        onChange({ ...filters, [field]: value })
    }

    // Pobiera prawdziwą lokalizację z przeglądarki (użytkownik musi się zgodzić)
    const requestLocation = () => {
        if (!('geolocation' in navigator)) {
            setLocationStatus('Ta przeglądarka nie udostępnia lokalizacji.')
            return
        }

        setLocationStatus('Pobieram lokalizację…')

        navigator.geolocation.getCurrentPosition(
            (position) => {
                onCoordinatesChange({
                    lat: position.coords.latitude,
                    lng: position.coords.longitude,
                })
                setLocationStatus('')
            },
            () => {
                setLocationStatus('Nie udało się pobrać lokalizacji (brak zgody lub sygnału).')
            },
            { timeout: 10000 }
        )
    }

    const clearLocation = () => {
        onCoordinatesChange(null)
        update('radiusKm', null)
    }

    return (
        <div className="discover-filters" id="discover-filters">
            <div className="discover-filters-grid">
                {/* CENA */}
                <fieldset className="discover-filter-group">
                    <legend>Cena</legend>

                    <p className="discover-filter-note">
                        Maksymalna cena: <strong>{budget} zł</strong> (zmienisz suwakiem budżetu).
                    </p>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.freeOnly}
                            onChange={(e) => update('freeOnly', e.target.checked)}
                        />
                        Tylko bezpłatne
                    </label>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.includeUnknownPrice}
                            onChange={(e) => update('includeUnknownPrice', e.target.checked)}
                        />
                        Pokazuj wydarzenia bez podanej ceny
                    </label>
                </fieldset>

                {/* MIEJSCE I GODZINA */}
                <fieldset className="discover-filter-group">
                    <legend>Miejsce i czas</legend>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.indoorOnly}
                            onChange={(e) => update('indoorOnly', e.target.checked)}
                        />
                        Tylko w pomieszczeniu
                    </label>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.timeKnownOnly}
                            onChange={(e) => update('timeKnownOnly', e.target.checked)}
                        />
                        Tylko ze znaną godziną rozpoczęcia
                    </label>

                    <p className="discover-filter-note">
                        Wydarzenia, przy których źródło nie podaje tej informacji, są wtedy pomijane.
                    </p>
                </fieldset>

                {/* ODBIORCY I JĘZYK */}
                <fieldset className="discover-filter-group">
                    <legend>Dla kogo</legend>

                    <div className="form-field">
                        <label htmlFor="filter-audience">Grupa odbiorców</label>
                        <select
                            id="filter-audience"
                            value={filters.audience}
                            onChange={(e) => update('audience', e.target.value)}
                        >
                            <option value="">Dowolna</option>
                            {Object.entries(AUDIENCE_LABELS).map(([value, label]) => (
                                <option key={value} value={value}>
                                    {label}
                                </option>
                            ))}
                        </select>
                    </div>

                    <div className="form-field">
                        <label htmlFor="filter-language">Język wydarzenia</label>
                        <select
                            id="filter-language"
                            value={filters.language}
                            onChange={(e) => update('language', e.target.value)}
                        >
                            <option value="">Dowolny</option>
                            {Object.entries(LANGUAGE_LABELS).map(([value, label]) => (
                                <option key={value} value={value}>
                                    {label}
                                </option>
                            ))}
                        </select>
                    </div>
                </fieldset>

                {/* ODLEGŁOŚĆ */}
                <fieldset className="discover-filter-group">
                    <legend>Odległość</legend>

                    {coordinates === null ? (
                        <button type="button" className="discover-outline-button" onClick={requestLocation}>
                            <LocateFixed size={15} />
                            Użyj mojej lokalizacji
                        </button>
                    ) : (
                        <div className="discover-location-ok">
                            <span>
                                <LocateFixed size={15} />
                                Lokalizacja ustawiona
                            </span>
                            <button type="button" className="text-button" onClick={clearLocation}>
                                Usuń
                            </button>
                        </div>
                    )}

                    {locationStatus && <p className="discover-filter-note">{locationStatus}</p>}

                    <div className="form-field">
                        <label htmlFor="filter-radius">Maksymalnie</label>
                        <select
                            id="filter-radius"
                            value={filters.radiusKm ?? ''}
                            disabled={coordinates === null}
                            onChange={(e) =>
                                update('radiusKm', e.target.value === '' ? null : Number(e.target.value))
                            }
                        >
                            <option value="">Bez limitu</option>
                            {RADIUS_OPTIONS.map((km) => (
                                <option key={km} value={km}>
                                    {km} km
                                </option>
                            ))}
                        </select>
                    </div>

                    {coordinates === null && (
                        <p className="discover-filter-note">
                            Filtr odległości wymaga lokalizacji z urządzenia.
                        </p>
                    )}
                </fieldset>
            </div>

            <div className="discover-filters-footer">
                <button type="button" className="text-button" onClick={onReset}>
                    <RotateCcw size={14} />
                    Wyczyść filtry
                </button>
            </div>
        </div>
    )
}

export default EventFilters
