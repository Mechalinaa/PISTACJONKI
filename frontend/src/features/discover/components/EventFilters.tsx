import { useState } from 'react'
import { LocateFixed, MapPin, RotateCcw } from 'lucide-react'

import type { ExtraFilters } from '../types/event'
import { AUDIENCE_GROUPS, getAudienceLabel } from '../utils/eventUtils'
import { districtPoint } from '../utils/districts'
import type { District, StartPoint } from '../utils/districts'
import { useTranslation } from 'react-i18next'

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
    const { t } = useTranslation()
    const [locationStatus, setLocationStatus] = useState('')

    // Zmienia jeden filtr
    const update = <K extends keyof ExtraFilters>(field: K, value: ExtraFilters[K]) => {
        onChange({ ...filters, [field]: value })
    }

    // Pobiera prawdziwą lokalizację z przeglądarki (użytkownik musi się zgodzić)
    const requestLocation = () => {
        if (!('geolocation' in navigator)) {
            setLocationStatus(t('filters.location.unsupported'))
            return
        }

        setLocationStatus(t('filters.location.loading'))

        navigator.geolocation.getCurrentPosition(
            (position) => {
                onOriginChange({
                    lat: position.coords.latitude,
                    lng: position.coords.longitude,
                    label: t('filters.location.yours'),
                    source: 'device',
                })
                setLocationStatus('')
            },
            () => {
                setLocationStatus(t('filters.location.failed'))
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
                    <legend>{t('filters.price')}</legend>

                    <p className="discover-filter-note">
                        {t('filters.budget')} <strong>{budgetLabel}</strong> {t('filters.budgetHint')}
                    </p>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.freeOnly}
                            onChange={(e) => update('freeOnly', e.target.checked)}
                        />
                        {t('filters.freeOnly')}
                    </label>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.includeUnknownPrice}
                            onChange={(e) => update('includeUnknownPrice', e.target.checked)}
                        />
                        {t('filters.includeUnknownPrice')}
                    </label>
                </fieldset>

                {/* GODZINA (bez filtra „pod dachem”: źródła prawie nigdy nie podają pola indoor) */}
                <fieldset className="discover-filter-group">
                    <legend>{t('filters.time')}</legend>

                    <label className="discover-checkbox">
                        <input
                            type="checkbox"
                            checked={filters.timeKnownOnly}
                            onChange={(e) => update('timeKnownOnly', e.target.checked)}
                        />
                        {t('filters.timeKnownOnly')}
                    </label>

                    <p className="discover-filter-note">
                        {t('filters.timeKnownHint')}
                    </p>
                </fieldset>

                {/* ODBIORCY (bez filtra języka: źródła nie podają języka wydarzeń) */}
                <fieldset className="discover-filter-group">
                    <legend>{t('filters.forWhom')}</legend>

                    <div className="form-field">
                        <label htmlFor="filter-audience">{t('filters.audience')}</label>
                        <select
                            id="filter-audience"
                            value={filters.audience}
                            onChange={(e) => update('audience', e.target.value)}
                        >
                            <option value="">{t('filters.any')}</option>
                            {AUDIENCE_GROUPS.map((value) => (
                                <option key={value} value={value}>
                                    {getAudienceLabel(value)}
                                </option>
                            ))}
                        </select>
                    </div>

                    <p className="discover-filter-note">
                        {t('filters.audienceHint')}
                    </p>
                </fieldset>

                {/* ODLEGŁOŚĆ */}
                <fieldset className="discover-filter-group">
                    <legend>{t('filters.distance')}</legend>

                    {origin === null ? (
                        <>
                            <button type="button" className="discover-outline-button" onClick={requestLocation}>
                                <LocateFixed size={15} />
                                {t('filters.useLocation')}
                            </button>

                            {districts.length > 0 && (
                                <div className="form-field">
                                    <label htmlFor="filter-district">{t('filters.orDistrict')}</label>
                                    <select
                                        id="filter-district"
                                        value=""
                                        onChange={(e) => chooseDistrict(e.target.value)}
                                    >
                                        <option value="">{t('filters.choose')}</option>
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
                                {t('filters.startLabel', { label: origin.label })}
                            </span>
                            <button type="button" className="text-button" onClick={clearLocation}>
                                {t('common.remove')}
                            </button>
                        </div>
                    )}

                    {locationStatus && <p className="discover-filter-note">{locationStatus}</p>}

                    <div className="form-field">
                        <label htmlFor="filter-radius">{t('filters.maximum')}</label>
                        <select
                            id="filter-radius"
                            value={filters.radiusKm ?? ''}
                            disabled={origin === null}
                            onChange={(e) =>
                                update('radiusKm', e.target.value === '' ? null : Number(e.target.value))
                            }
                        >
                            <option value="">{t('filters.noLimit')}</option>
                            {RADIUS_OPTIONS.map((km) => (
                                <option key={km} value={km}>
                                    {km} km
                                </option>
                            ))}
                        </select>
                    </div>

                    <p className="discover-filter-note">
                        {origin === null ? `${t('filters.needsStart')} ` : ''}
                        {t('filters.coordinatesNote', { with: coordinateStats.withCoordinates, total: coordinateStats.total })}
                    </p>
                </fieldset>
            </div>

            <div className="discover-filters-footer">
                <button type="button" className="text-button" onClick={onReset}>
                    <RotateCcw size={14} />
                    {t('filters.reset')}
                </button>
            </div>
        </div>
    )
}

export default EventFilters
