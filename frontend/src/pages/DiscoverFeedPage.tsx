import { useState } from 'react'
import { CalendarDays, CircleAlert, RefreshCw, SearchX, SlidersHorizontal } from 'lucide-react'

import EventGrid, { EventGridSkeleton } from '../features/discover/components/EventGrid'
import EventDetails from '../features/discover/components/EventDetails'
import { useEvents } from '../features/discover/hooks/useEvents'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import { useRecommendationProfile } from '../features/discover/hooks/useSearchProfiles'
import { SELF_OPTION_ID } from '../features/discover/utils/profileMapping'
import { hasInterests, matchEvents } from '../features/discover/utils/matching'
import { getTodayDate, pluralizeEvents, toIsoWithOffset } from '../features/discover/utils/eventUtils'
import type { Event, EventQuery } from '../features/discover/types/event'
import { useAuth } from '../features/auth/useAuth'

import '../features/discover/discover.css'
import './search.css'
import './discover-feed.css'

// Odkrywaj (zalogowany):
// - są zapisane zainteresowania → TYLKO wydarzenia do nich dopasowane (matchEvents, ten sam mechanizm co w planowaniu),
// - brak zainteresowań → wszystkie wydarzenia, pokazywane partiami („Pokaż więcej”).
// Pusta lista przy zapisanych zainteresowaniach to „brak rekomendacji”, a nie „brak preferencji”.

const DAYS_AHEAD = 14
const PAGE_SIZE = 12
// Backend zwraca maksymalnie 500 wydarzeń na zapytanie i nie ma stronicowania (offset/page)
const MAX_RESULTS = 500

function addDays(dateKey: string, days: number): string {
    const date = new Date(`${dateKey}T12:00:00Z`)
    date.setUTCDate(date.getUTCDate() + days)
    return date.toISOString().slice(0, 10)
}

type DiscoverFeedPageProps = {
    onEditPreferences: () => void
    onPlanDay: () => void
}

function DiscoverFeedPage({ onEditPreferences, onPlanDay }: DiscoverFeedPageProps) {
    const { me } = useAuth()
    const saved = useSavedEvents(me ? me.id : null)
    const recommendation = useRecommendationProfile(SELF_OPTION_ID)
    const profile = recommendation.profile
    const [visibleCount, setVisibleCount] = useState(PAGE_SIZE)
    const [details, setDetails] = useState<Event | null>(null)

    const today = getTodayDate()
    const [query] = useState<EventQuery>(() => ({
        from: new Date().toISOString(),
        to: toIsoWithOffset(addDays(today, DAYS_AHEAD), '23:59'),
        limit: MAX_RESULTS,
    }))
    const { events, loading, error, retry } = useEvents(query)

    const withInterests = profile !== null && hasInterests(profile)
    const match = withInterests ? matchEvents(events, profile) : null
    const list = match ? match.events : events
    const shown = list.slice(0, visibleCount)

    const header = (
        <div className="feed-header">
            <h1>Odkrywaj</h1>
            {!recommendation.loading && profile && (
                <p className="feed-subtitle">
                    {withInterests
                        ? `Dla Ciebie: ${profile.interests.all.map((interest) => interest.name).join(', ')}`
                        : 'Wszystkie wydarzenia'}
                </p>
            )}
        </div>
    )

    if (error || recommendation.error) {
        return (
            <div className="dashboard feed-page">
                {header}
                <div className="search-empty" role="alert">
                    <CircleAlert size={28} aria-hidden="true" />
                    <h2>Nie udało się wczytać wydarzeń</h2>
                    <button
                        type="button"
                        className="feed-button"
                        onClick={() => {
                            retry()
                            recommendation.reload()
                        }}
                    >
                        <RefreshCw size={18} aria-hidden="true" />
                        Spróbuj ponownie
                    </button>
                </div>
            </div>
        )
    }

    if (loading || recommendation.loading || !profile) {
        return (
            <div className="dashboard feed-page">
                {header}
                <EventGridSkeleton />
            </div>
        )
    }

    return (
        <div className="dashboard feed-page">
            {header}

            {withInterests && list.length === 0 ? (
                // Preferencje są, ale nic do nich nie pasuje – NIE podmieniamy na przypadkowe wydarzenia
                <div className="search-empty" role="status">
                    <SearchX size={28} aria-hidden="true" />
                    <h2>Brak wydarzeń dla Twoich zainteresowań</h2>
                    <p>W najbliższych {DAYS_AHEAD} dniach nic nie pasuje.</p>
                    <div className="feed-actions">
                        <button type="button" className="feed-button" onClick={onEditPreferences}>
                            <SlidersHorizontal size={18} aria-hidden="true" />
                            Zmień preferencje
                        </button>
                        <button type="button" className="feed-button" onClick={onPlanDay}>
                            <CalendarDays size={18} aria-hidden="true" />
                            Zaplanuj swój dzień
                        </button>
                    </div>
                </div>
            ) : list.length === 0 ? (
                <div className="search-empty" role="status">
                    <SearchX size={28} aria-hidden="true" />
                    <h2>Brak nadchodzących wydarzeń</h2>
                </div>
            ) : (
                <>
                    <p className="feed-count" aria-live="polite">
                        {list.length} {pluralizeEvents(list.length)}
                    </p>
                    <EventGrid
                        events={shown}
                        matches={match?.matches ?? null}
                        isGroup={false}
                        isSaved={saved.isSaved}
                        onToggleSave={saved.toggleSaved}
                        onOpenDetails={setDetails}
                    />
                    {shown.length < list.length && (
                        <div className="feed-more">
                            <button
                                type="button"
                                className="feed-button primary"
                                onClick={() => setVisibleCount((count) => count + PAGE_SIZE)}
                            >
                                Pokaż więcej ({list.length - shown.length})
                            </button>
                        </div>
                    )}
                </>
            )}

            {details && (
                <EventDetails
                    event={details}
                    match={match?.matches.get(details.id) ?? null}
                    isGroup={false}
                    isSaved={saved.isSaved(details.id)}
                    onToggleSave={saved.toggleSaved}
                    onClose={() => setDetails(null)}
                />
            )}
        </div>
    )
}

export default DiscoverFeedPage
