import { useState } from 'react'
import { LocateFixed, MapPin, RotateCcw } from 'lucide-react'

import type { ExtraFilters } from '../types/event'
import { AUDIENCE_LABELS } from '../utils/eventUtils'
import { districtPoint } from '../utils/districts'
import type { District, StartPoint } from '../utils/districts'

type EventFiltersProps = {
    filters: ExtraFilters
    onChange: (filters: ExtraFilters) => void
    onReset: () => void
    budgetLabel: string
    origin: StartPoint | null
    onOriginChange: (origin: StartPoint | null) => void
    districts: District[]
    // Ile wydarzeń (spełniających pozostałe kryteria) ma współrzędne – do uczciwej informacji o promieniu
    coordinateStats: { withCoordinates: number; total: number }
}

const RADIUS_OPTIONS = [1, 3, 5, 10, 25]

// Panel dodatkowych filtrów. Widoczne = stosowane (w obu trybach).
function EventFilters({
    filters,
    onChange,
    onReset,
    budgetLabel,
    origin,
    onOriginChange,
    districts,
    coordinateStats,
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
                onOriginChange({
                    lat: position.coords.latitude,
                    lng: position.coords.longitude,
                    label: 'Twoja lokalizacja',
                    source: 'device',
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
        onOriginChange(null)
        update('radiusKm', null)
    }

    const chooseDistrict = (id: string) => {
        const district = districts.find((d) => d.id === id)
        if (district) onOriginChange(districtPoint(district))
    }

    return (
        <div className="discover-filters" id="discover-filters">
            <div className="discover-filters-grid">
                {/* CENA */}
                <fieldset className="discover-filter-group">
                    <legend>Cena</legend>

                    <p className="discover-filter-note">
                        Budżet: <strong>{budgetLabel}</strong> (zmienisz suwakiem budżetu).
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

                {/* GODZINA (bez filtra „pod dachem”: źródła prawie nigdy nie podają pola indoor) */}
                <fieldset className="discover-filter-group">
                    <legend>Godzina</legend>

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

                {/* ODBIORCY (bez filtra języka: źródła nie podają języka wydarzeń) */}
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

                    <p className="discover-filter-note">
                        Tylko wydarzenia, przy których źródło podaje grupę odbiorców.
                    </p>
                </fieldset>

                {/* ODLEGŁOŚĆ */}
                <fieldset className="discover-filter-group">
                    <legend>Odległość</legend>

                    {origin === null ? (
                        <>
                            <button type="button" className="discover-outline-button" onClick={requestLocation}>
                                <LocateFixed size={15} />
                                Użyj mojej lokalizacji
                            </button>

                            {districts.length > 0 && (
                                <div className="form-field">
                                    <label htmlFor="filter-district">albo wybierz dzielnicę</label>
                                    <select
                                        id="filter-district"
                                        value=""
                                        onChange={(e) => chooseDistrict(e.target.value)}
                                    >
                                        <option value="">Wybierz…</option>
                                        {districts.map((district) => (
                                            <option key={district.id} value={district.id}>
                                                {district.name}
                                            </option>
                                        ))}
                                    </select>
                                </div>
                            )}
                        </>
                    ) : (
                        <div className="discover-location-ok">
                            <span>
                                {origin.source === 'device' ? <LocateFixed size={15} /> : <MapPin size={15} />}
                                Start: {origin.label}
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
                            disabled={origin === null}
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

                    <p className="discover-filter-note">
                        {origin === null ? 'Filtr odległości wymaga punktu startu. ' : ''}
                        Współrzędne ma {coordinateStats.withCoordinates} z {coordinateStats.total} pasujących
                        wydarzeń – pozostałe przy wybranym promieniu pomijamy (nie zgadujemy ich położenia).
                    </p>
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
