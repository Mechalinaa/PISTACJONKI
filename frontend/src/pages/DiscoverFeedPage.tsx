import { useState } from 'react'
import type { ReactNode } from 'react'
import { CalendarDays, CircleAlert, RefreshCw, SearchX, SlidersHorizontal } from 'lucide-react'

import EventGrid, { EventGridSkeleton } from '../features/discover/components/EventGrid'
import EventDetails from '../features/discover/components/EventDetails'
import { useEvents } from '../features/discover/hooks/useEvents'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import { useRecommendationProfile } from '../features/discover/hooks/useSearchProfiles'
import { SELF_OPTION_ID } from '../features/discover/utils/profileMapping'
import { hasInterests, matchEvents } from '../features/discover/utils/matching'
import { getTodayDate, toIsoWithOffset } from '../features/discover/utils/eventUtils'
import type { Event, EventQuery } from '../features/discover/types/event'
import { useAuth } from '../features/auth/useAuth'
import { useTranslation } from 'react-i18next'

import '../features/discover/discover.css'
import './search.css'
import './discover-feed.css'

// Odkrywaj (zalogowany):
// - „Wydarzenia dla Ciebie” – dopasowane do zapisanych zainteresowań (matchEvents, ten sam mechanizm co w planowaniu),
// - pod nimi „Wszystkie wydarzenia” – reszta nadchodzących (bez tych, które już są wyżej).
// Bez zapisanych zainteresowań: zachęta do ustawienia preferencji + wszystkie wydarzenia.
// Każda sekcja pokazuje wydarzenia partiami („Pokaż więcej”).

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

type FeedSectionProps = {
    id: string
    title: string
    events: Event[]
    visible: number
    onMore: () => void
    matches: Parameters<typeof EventGrid>[0]['matches']
    saved: ReturnType<typeof useSavedEvents>
    onOpenDetails: (event: Event) => void
    empty: ReactNode
}

// Sekcja listy: nagłówek z liczbą, siatka kart i „Pokaż więcej”
function FeedSection({ id, title, events, visible, onMore, matches, saved, onOpenDetails, empty }: FeedSectionProps) {
    const { t } = useTranslation()
    const shown = events.slice(0, visible)
    return (
        <section className="feed-section" aria-labelledby={id}>
            <div className="feed-section-header">
                <h2 id={id}>{title}</h2>
                {events.length > 0 && (
                    <span className="feed-count">
                        {t('events.count', { count: events.length })}
                    </span>
                )}
            </div>
            {events.length === 0 ? (
                empty
            ) : (
                <>
                    <EventGrid
                        events={shown}
                        matches={matches}
                        isGroup={false}
                        isSaved={saved.isSaved}
                        onToggleSave={saved.toggleSaved}
                        onOpenDetails={onOpenDetails}
                    />
                    {shown.length < events.length && (
                        <div className="feed-more">
                            <button type="button" className="feed-button primary" onClick={onMore}>
                                {t('common.showMore', { count: events.length - shown.length })}
                            </button>
                        </div>
                    )}
                </>
            )}
        </section>
    )
}

function DiscoverFeedPage({ onEditPreferences, onPlanDay }: DiscoverFeedPageProps) {
    const { t } = useTranslation()
    const { me } = useAuth()
    const saved = useSavedEvents(me ? me.id : null)
    const recommendation = useRecommendationProfile(SELF_OPTION_ID)
    const profile = recommendation.profile
    const [forYouCount, setForYouCount] = useState(PAGE_SIZE)
    const [allCount, setAllCount] = useState(PAGE_SIZE)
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
    const forYou = match ? match.events : []
    const forYouIds = new Set(forYou.map((event) => event.id))
    const rest = events.filter((event) => !forYouIds.has(event.id))

    const header = (
        <div className="feed-header">
            <h1>{t('pages.discover')}</h1>
            {!recommendation.loading && profile && (
                <p className="feed-subtitle">
                    {withInterests
                        ? t('feed.yourInterests', { list: profile.interests.all.map((interest) => interest.name).join(', ') })
                        : t('feed.setInterests')}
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
                    <h2>{t('events.loadFailedTitle')}</h2>
                    <button
                        type="button"
                        className="feed-button"
                        onClick={() => {
                            retry()
                            recommendation.reload()
                        }}
                    >
                        <RefreshCw size={18} aria-hidden="true" />
                        {t('common.retry')}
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

            {withInterests && (
                <FeedSection
                    id="feed-for-you"
                    title={t('feed.forYou')}
                    events={forYou}
                    visible={forYouCount}
                    onMore={() => setForYouCount((count) => count + PAGE_SIZE)}
                    matches={match?.matches ?? null}
                    saved={saved}
                    onOpenDetails={setDetails}
                    empty={
                        // Preferencje są, ale nic do nich nie pasuje – NIE podmieniamy na przypadkowe wydarzenia
                        <div className="search-empty" role="status">
                            <SearchX size={28} aria-hidden="true" />
                            <h3>{t('feed.noneForYou')}</h3>
                            <p>{t('feed.nothingInDays', { days: DAYS_AHEAD })}</p>
                            <div className="feed-actions">
                                <button type="button" className="feed-button" onClick={onEditPreferences}>
                                    <SlidersHorizontal size={18} aria-hidden="true" />
                                    {t('feed.changePrefs')}
                                </button>
                                <button type="button" className="feed-button" onClick={onPlanDay}>
                                    <CalendarDays size={18} aria-hidden="true" />
                                    {t('pages.plan')}
                                </button>
                            </div>
                        </div>
                    }
                />
            )}

            <FeedSection
                id="feed-all"
                title={t('feed.all')}
                events={rest}
                visible={allCount}
                onMore={() => setAllCount((count) => count + PAGE_SIZE)}
                matches={null}
                saved={saved}
                onOpenDetails={setDetails}
                empty={
                    <div className="search-empty" role="status">
                        <SearchX size={28} aria-hidden="true" />
                        <h3>{withInterests ? t('feed.noOther') : t('feed.noUpcoming')}</h3>
                    </div>
                }
            />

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
