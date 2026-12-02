import { useState } from 'react'
import { Bus, LocateFixed, Map as MapIcon, TriangleAlert } from 'lucide-react'

import { transitErrorMessage } from '../transitService'
import type { OriginInput, PlannedRoute } from '../transitTypes'
import TransitRouteMap from './TransitRouteMap'
import '../transit.css'

type TransitPanelProps = {
    active: boolean // w planie są już dojazdy
    routes: PlannedRoute[] // trasy w planie (do mapy)
    warnings: string[] // ostrzeżenia ostatniego wyznaczenia (nie zdążysz, brak połączenia…)
    stale?: boolean // plan zmienił się po wyznaczeniu tras
    disabled?: boolean
    onApply: (origin: OriginInput, bufferMinutes: number) => Promise<void>
    onClear: () => Promise<void>
}

type Located = { lat: number; lon: number }

// „Jadę komunikacją miejską – podaj mi trasę”: punkt startu (adres albo geolokalizacja za zgodą),
// zapas przed startem wydarzeń, wynik (ostrzeżenia) i mapa tras. Logika zapisu jest w rodzicu
// (zalogowany: backend dopisuje punkty TRANSIT; gość: localStorage).
function TransitPanel({ active, routes, warnings, stale, disabled, onApply, onClear }: TransitPanelProps) {
    const [checked, setChecked] = useState(active || Boolean(stale))
    const [address, setAddress] = useState('')
    const [located, setLocated] = useState<Located | null>(null)
    const [locating, setLocating] = useState(false)
    const [buffer, setBuffer] = useState(5)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const [showMap, setShowMap] = useState(true)

    const toggle = async (next: boolean) => {
        setChecked(next)
        setError(null)
        if (!next && active) {
            setBusy(true)
            try {
                await onClear()
            } catch (e) {
                setError(transitErrorMessage(e))
                setChecked(true)
            } finally {
                setBusy(false)
            }
        }
    }

    // Przeglądarka sama pyta o zgodę; bez zgody zostaje adres
    const locate = () => {
        setError(null)
        if (!('geolocation' in navigator)) {
            setError('Ta przeglądarka nie udostępnia lokalizacji – wpisz adres.')
            return
        }
        setLocating(true)
        navigator.geolocation.getCurrentPosition(
            (position) => {
                setLocated({ lat: position.coords.latitude, lon: position.coords.longitude })
                setAddress('')
                setLocating(false)
            },
            () => {
                setError('Nie udało się pobrać lokalizacji (brak zgody albo sygnału) – wpisz adres.')
                setLocating(false)
            },
            { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 }
        )
    }

    const submit = async () => {
        const origin: OriginInput | null = located
            ? { lat: located.lat, lon: located.lon, label: 'Twoja lokalizacja' }
            : address.trim()
              ? { address: address.trim() }
              : null
        if (!origin) {
            setError('Podaj adres startowy albo użyj swojej lokalizacji.')
            return
        }
        setBusy(true)
        setError(null)
        try {
            await onApply(origin, buffer)
            setShowMap(true)
        } catch (e) {
            setError(transitErrorMessage(e))
        } finally {
            setBusy(false)
        }
    }

    return (
        <section className="transit-panel" aria-label="Dojazd komunikacją miejską">
            <label className="transit-toggle">
                <input type="checkbox" checked={checked} disabled={disabled || busy} onChange={(e) => void toggle(e.target.checked)} />
                <Bus size={18} aria-hidden="true" />
                <span>Jadę komunikacją miejską – podaj mi trasę</span>
            </label>

            {checked && (
                <div className="transit-form">
                    <div className="transit-origin">
                        <label>
                            Skąd wyruszasz?
                            <input
                                type="text"
                                placeholder="np. Grunwaldzka 100 albo Oliwa"
                                value={located ? 'Twoja lokalizacja' : address}
                                disabled={busy}
                                onChange={(e) => {
                                    setLocated(null)
                                    setAddress(e.target.value)
                                }}
                                onKeyDown={(e) => e.key === 'Enter' && void submit()}
                            />
                        </label>
                        <button type="button" className="ui-button-outline" disabled={busy || locating} onClick={locate}>
                            <LocateFixed size={16} /> {locating ? 'Ustalam…' : 'Moja lokalizacja'}
                        </button>
                    </div>
                    <p className="muted transit-note">
                        Lokalizację pobieramy tylko po kliknięciu i tylko do wyznaczenia trasy (Twoja przeglądarka zapyta o zgodę).
                    </p>
                    <div className="transit-actions">
                        <label>
                            Zapas przed startem
                            <select value={buffer} disabled={busy} onChange={(e) => setBuffer(Number(e.target.value))}>
                                {[0, 5, 10, 15].map((m) => <option key={m} value={m}>{m} min</option>)}
                            </select>
                        </label>
                        <button type="button" className="submit-button" disabled={busy || disabled} onClick={() => void submit()}>
                            {busy ? 'Wyznaczam trasy…' : active ? 'Wyznacz ponownie' : 'Wyznacz trasy'}
                        </button>
                    </div>

                    {error && <p className="ui-alert error" role="alert">{error}</p>}
                    {stale && (
                        <p className="ui-alert" role="status">Plan się zmienił – wyznacz trasy ponownie.</p>
                    )}
                    {warnings.length > 0 && (
                        <ul className="ui-alert error transit-warnings" role="alert">
                            {warnings.map((w) => (
                                <li key={w}><TriangleAlert size={14} aria-hidden="true" /> {w}</li>
                            ))}
                        </ul>
                    )}
                    {active && routes.length > 0 && (
                        <>
                            <button type="button" className="ui-button-outline transit-map-toggle" onClick={() => setShowMap((v) => !v)} aria-expanded={showMap}>
                                <MapIcon size={16} /> {showMap ? 'Ukryj mapę tras' : 'Pokaż mapę tras'}
                            </button>
                            {showMap && <TransitRouteMap routes={routes} className="transit-map" />}
                        </>
                    )}
                    <p className="muted transit-note">Rozkład: ZTM w Gdańsku (GTFS, opóźnienia na żywo), trasy piesze: OpenStreetMap.</p>
                </div>
            )}
        </section>
    )
}

export default TransitPanel
