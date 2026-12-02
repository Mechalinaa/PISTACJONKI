import { useState } from 'react'
import { ArrowLeft, CircleAlert, RefreshCw } from 'lucide-react'

import MapView from '../features/discover/components/MapView'
import EventDetails from '../features/discover/components/EventDetails'
import AccountPrompt from '../features/auth/components/AccountPrompt'
import { useEvents } from '../features/discover/hooks/useEvents'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import { useAuth } from '../features/auth/useAuth'
import { getTodayDate, pluralizeEvents, toIsoWithOffset } from '../features/discover/utils/eventUtils'
import type { Event, EventQuery } from '../features/discover/types/event'

import '../features/discover/discover.css'
import './search.css'
import './guest-map.css'

// Mapa wydarzeń dla gościa (/mapa bez logowania). Ten sam komponent mapy co w zakładce „Mapa”
// zalogowanego użytkownika (MapView → EventsMap) i ten sam GET /api/events – tylko prostsza prezentacja.

type Range = 'today' | 'tomorrow' | 'week'

const RANGES: { value: Range; label: string; days: [number, number] }[] = [
    { value: 'today', label: 'Dzisiaj', days: [0, 0] },
    { value: 'tomorrow', label: 'Jutro', days: [1, 1] },
    { value: 'week', label: 'Najbliższe 7 dni', days: [0, 6] },
]

function addDays(dateKey: string, days: number): string {
    const date = new Date(`${dateKey}T12:00:00Z`)
    date.setUTCDate(date.getUTCDate() + days)
    return date.toISOString().slice(0, 10)
}

type GuestMapPageProps = {
    onHome?: () => void // gość: przycisk „Strona główna”; zalogowany ma menu boczne
    onLogin: () => void
    onRegister: () => void
}

// Używany też w zakładce „Mapa” zalogowanego użytkownika (bez przycisku powrotu, z zapisywaniem wydarzeń).
function GuestMapPage({ onHome, onLogin, onRegister }: GuestMapPageProps) {
    const [range, setRange] = useState<Range>('today')
    const [details, setDetails] = useState<Event | null>(null)
    const [accountPrompt, setAccountPrompt] = useState(false)
    const { status, me } = useAuth()
    const isLoggedIn = status === 'authenticated'
    const saved = useSavedEvents(isLoggedIn && me ? me.id : null)

    const today = getTodayDate()
    const [startDay, endDay] = (RANGES.find((item) => item.value === range) ?? RANGES[0]).days
    const query: EventQuery = {
        from: toIsoWithOffset(addDays(today, startDay), '00:00'),
        to: toIsoWithOffset(addDays(today, endDay), '23:59'),
        limit: 500,
    }
    const { events, loading, error, retry } = useEvents(query)
    const located = events.filter((event) => event.venue.lat !== null && event.venue.lng !== null).length

    return (
        <div className="dashboard guest-map-page">
            <div className="guest-map-top">
                {onHome && (
                    <button type="button" className="guest-map-back" onClick={onHome}>
                        <ArrowLeft size={22} aria-hidden="true" />
                        Strona główna
                    </button>
                )}
                <h1>Mapa wydarzeń</h1>
            </div>

            <fieldset className="guest-map-range">
                <legend className="visually-hidden">Kiedy?</legend>
                {RANGES.map((item) => (
                    <label key={item.value} className={`search-chip ${range === item.value ? 'selected' : ''}`}>
                        <input
                            type="radio"
                            name="guest-map-range"
                            value={item.value}
                            checked={range === item.value}
                            onChange={() => setRange(item.value)}
                        />
                        <span>{item.label}</span>
                    </label>
                ))}
            </fieldset>

            <p className="guest-map-status" role="status" aria-live="polite">
                {loading
                    ? 'Wczytuję wydarzenia…'
                    : error
                      ? ''
                      : `Na mapie: ${located} ${pluralizeEvents(located)}. Kliknij pinezkę, aby zobaczyć szczegóły.`}
            </p>

            {error ? (
                <div className="search-empty" role="alert">
                    <CircleAlert size={28} aria-hidden="true" />
                    <h2>Nie udało się pobrać wydarzeń</h2>
                    <button type="button" className="search-reset" onClick={retry}>
                        <RefreshCw size={17} aria-hidden="true" />
                        Spróbuj ponownie
                    </button>
                </div>
            ) : (
                <MapView events={events} onOpenDetails={setDetails} large />
            )}

            {details && (
                <EventDetails
                    event={details}
                    match={null}
                    isGroup={false}
                    isSaved={isLoggedIn && saved.isSaved(details.id)}
                    onToggleSave={(id) => (isLoggedIn ? saved.toggleSaved(id) : setAccountPrompt(true))}
                    onClose={() => setDetails(null)}
                />
            )}

            {accountPrompt && (
                <AccountPrompt onLogin={onLogin} onRegister={onRegister} onClose={() => setAccountPrompt(false)} />
            )}
        </div>
    )
}

export default GuestMapPage
