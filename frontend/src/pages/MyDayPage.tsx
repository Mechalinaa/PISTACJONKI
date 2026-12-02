import { useState } from 'react'
import { CloudRain, MapPin, X } from 'lucide-react'

import { ErrorBox, LoadingBox } from '../components/LoadState'
import EventDetails from '../features/discover/components/EventDetails'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import type { Event } from '../features/discover/types/event'
import GoingButton from '../features/myday/components/GoingButton'
import { groupByDay } from '../features/myday/groupByDay'
import type { DayGroup } from '../features/myday/groupByDay'
import { useMyDay } from '../features/myday/useMyDay'
import { usePlanBEvents } from '../features/myday/usePlanBEvents'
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

// Dzień w „Mój dzień”: wydarzenia „Wybieram się” i – pod nimi – Plan B na ten dzień
interface DaySection {
    dateKey: string
    label: string
    going: Event[]
    planB: Event[]
}

function mergeDays(going: DayGroup[], planB: DayGroup[]): DaySection[] {
    const days = new Map<string, DaySection>()
    for (const group of going) days.set(group.dateKey, { dateKey: group.dateKey, label: group.label, going: group.events, planB: [] })
    for (const group of planB) {
        const day = days.get(group.dateKey)
        if (day) day.planB = group.events
        else days.set(group.dateKey, { dateKey: group.dateKey, label: group.label, going: [], planB: group.events })
    }
    return [...days.values()].sort((a, b) => a.dateKey.localeCompare(b.dateKey))
}

type MyDayPageProps = {
    onBrowse: () => void
}

// „Mój dzień” – wydarzenia, przy których użytkownik kliknął „Wybieram się” (także przez agenta),
// a pod planem każdego dnia – wydarzenia zapisane w Planie B (na deszcz) na ten dzień.
// Plan dnia z posiłkami jest w zakładce „Zaplanuj”.
function MyDayPage({ onBrowse }: MyDayPageProps) {
    const { state, refresh } = useMyDay()
    const [details, setDetails] = useState<Event | null>(null)
    const saved = useSavedEvents(state.userId)
    const planBSaved = useSavedEvents(state.userId, 'planB')
    const planB = usePlanBEvents(planBSaved.savedIds)

    const days = mergeDays(groupByDay(state.events), groupByDay(planB.events))

    const timeCell = (event: Event, dateKey: string) => {
        const time = startTime(event, dateKey)
        return (
            <span className={`my-day-time ${time ? '' : 'unknown'}`}>
                {time ?? (event.timeKnown === false ? 'Godzina: brak danych' : 'Trwa')}
            </span>
        )
    }

    const main = (event: Event) => (
        <div className="my-day-main">
            <button type="button" className="my-day-title" onClick={() => setDetails(event)}>
                {event.title}
            </button>
            <span className="my-day-place">
                <MapPin size={14} aria-hidden="true" />
                {event.venue.name}
            </span>
        </div>
    )

    let content
    if (state.status === 'idle' || (state.status === 'loading' && state.events.length === 0) || (days.length === 0 && planB.loading)) {
        content = <LoadingBox text="Wczytuję Twoje wydarzenia…" />
    } else if (state.status === 'error') {
        content = <ErrorBox error={new Error(state.error ?? '')} onRetry={() => void refresh()} />
    } else if (days.length === 0) {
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
                {days.map((day) => (
                    <section key={day.dateKey} className="my-day-day" aria-labelledby={`day-${day.dateKey}`}>
                        <h2 id={`day-${day.dateKey}`}>{day.label}</h2>
                        {day.going.length > 0 ? (
                            <ul className="my-day-list">
                                {day.going.map((event) => (
                                    <li key={event.id} className="my-day-item">
                                        {timeCell(event, day.dateKey)}
                                        {main(event)}
                                        <GoingButton eventId={event.id} compact />
                                    </li>
                                ))}
                            </ul>
                        ) : (
                            <p className="my-day-none">Na ten dzień masz tylko Plan B.</p>
                        )}

                        {day.planB.length > 0 && (
                            <div className="my-day-planb" aria-label={`Plan B – ${day.label}`}>
                                <h3>
                                    <CloudRain size={17} aria-hidden="true" />
                                    Plan B – na deszcz
                                </h3>
                                <ul className="my-day-list">
                                    {day.planB.map((event) => (
                                        <li key={event.id} className="my-day-item">
                                            {timeCell(event, day.dateKey)}
                                            {main(event)}
                                            <button
                                                type="button"
                                                className="my-day-planb-remove"
                                                onClick={() => planBSaved.toggleSaved(event.id)}
                                                aria-label={`Usuń z Planu B: ${event.title}`}
                                                title="Usuń z Planu B"
                                            >
                                                <X size={16} aria-hidden="true" />
                                                Usuń
                                            </button>
                                        </li>
                                    ))}
                                </ul>
                            </div>
                        )}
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

export default MyDayPage
