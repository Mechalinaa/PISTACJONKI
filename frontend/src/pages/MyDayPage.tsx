import { useState } from 'react'
import { MapPin } from 'lucide-react'

import { ErrorBox, LoadingBox } from '../components/LoadState'
import EventDetails from '../features/discover/components/EventDetails'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import type { Event } from '../features/discover/types/event'
import GoingButton from '../features/myday/components/GoingButton'
import { groupByDay } from '../features/myday/groupByDay'
import { useMyDay } from '../features/myday/useMyDay'
import '../features/discover/discover.css'
import '../features/myday/myday.css'

const TIME_ZONE = 'Europe/Warsaw'

function startTime(event: Event, dateKey: string): string | null {
    if (event.timeKnown === false) return null
    const start = new Date(event.start)
    const startKey = new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE }).format(start)
    if (startKey < dateKey) return null // trwa od wcześniejszego dnia
    return new Intl.DateTimeFormat('pl-PL', { timeZone: TIME_ZONE, hour: '2-digit', minute: '2-digit' }).format(start)
}

type MyDayPageProps = {
    onBrowse: () => void
}

// „Mój dzień” – wydarzenia, przy których użytkownik kliknął „Wybieram się” (także przez agenta).
// Tylko lista: dzień, godzina, nazwa, miejsce, szczegóły. Plan dnia z posiłkami jest w zakładce „Zaplanuj”.
function MyDayPage({ onBrowse }: MyDayPageProps) {
    const { state, refresh } = useMyDay()
    const [details, setDetails] = useState<Event | null>(null)
    const { me } = useMyDayUser()
    const saved = useSavedEvents(me)

    const groups = groupByDay(state.events)

    let content
    if (state.status === 'idle' || (state.status === 'loading' && state.events.length === 0)) {
        content = <LoadingBox text="Wczytuję Twoje wydarzenia…" />
    } else if (state.status === 'error') {
        content = <ErrorBox error={new Error(state.error ?? '')} onRetry={() => void refresh()} />
    } else if (groups.length === 0) {
        content = (
            <div className="ui-card my-day-empty">
                <p>Nie masz jeszcze zaplanowanych wydarzeń</p>
                <button type="button" className="submit-button" onClick={onBrowse}>
                    Przeglądaj wydarzenia
                </button>
            </div>
        )
    } else {
        content = (
            <div className="my-day-days">
                {groups.map((group) => (
                    <section key={group.dateKey} className="my-day-day" aria-labelledby={`day-${group.dateKey}`}>
                        <h2 id={`day-${group.dateKey}`}>{group.label}</h2>
                        <ul className="my-day-list">
                            {group.events.map((event) => {
                                const time = startTime(event, group.dateKey)
                                return (
                                    <li key={event.id} className="my-day-item">
                                        <span className={`my-day-time ${time ? '' : 'unknown'}`}>
                                            {time ?? (event.timeKnown === false ? 'Godzina: brak danych' : 'Trwa')}
                                        </span>
                                        <div className="my-day-main">
                                            <button type="button" className="my-day-title" onClick={() => setDetails(event)}>
                                                {event.title}
                                            </button>
                                            <span className="my-day-place">
                                                <MapPin size={14} aria-hidden="true" />
                                                {event.venue.name}
                                            </span>
                                        </div>
                                        <GoingButton eventId={event.id} compact />
                                    </li>
                                )
                            })}
                        </ul>
                    </section>
                ))}
            </div>
        )
    }

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <h1>Mój dzień</h1>
                </div>
            </section>

            {state.error && state.status === 'ready' && (
                <p className="ui-alert error" role="alert">
                    {state.error}
                </p>
            )}

            {content}

            {details && (
                <EventDetails
                    event={details}
                    match={null}
                    isGroup={false}
                    isSaved={saved.isSaved(details.id)}
                    onToggleSave={saved.toggleSaved}
                    onClose={() => setDetails(null)}
                />
            )}
        </div>
    )
}

// Id konta do zapisanych (zakładka jest tylko dla zalogowanych)
function useMyDayUser() {
    const { state } = useMyDay()
    return { me: state.userId }
}

export default MyDayPage
