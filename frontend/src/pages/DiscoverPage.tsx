import { useCallback, useEffect, useRef, useState } from 'react'
import {
    CalendarDays,
    ChevronDown,
    CircleAlert,
    Database,
    RefreshCw,
    SearchX,
    SlidersHorizontal,
    Sparkles,
} from 'lucide-react'

import SearchForm from '../features/discover/components/SearchForm'
import SearchModeSwitch from '../features/discover/components/SearchModeSwitch'
import EventFilters from '../features/discover/components/EventFilters'
import CategorySelector from '../features/discover/components/CategorySelector'
import ViewSwitcher from '../features/discover/components/ViewSwitcher'
import EventGrid, { EventGridSkeleton } from '../features/discover/components/EventGrid'
import MapView from '../features/discover/components/MapView'
import EventDetails from '../features/discover/components/EventDetails'

import { DEMO_PROFILES, MY_PROFILE_ID } from '../features/discover/data/demoProfiles'
import { useEvents } from '../features/discover/hooks/useEvents'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import { fetchEventSources } from '../services/eventsService'
import { useAuth } from '../features/auth/useAuth'
import AccountPrompt from '../features/auth/components/AccountPrompt'
import { USE_DEMO_DATA } from '../services/apiConfig'
import type {
    Event,
    EventQuery,
    EventSourceInfo,
    ExtraFilters,
    SearchFormValues,
    SearchMode,
    UserCoordinates,
    ViewMode,
} from '../features/discover/types/event'
import {
    getCategoryLabel,
    getProfileInterests,
    sortByMatch,
    toIsoWithOffset,
    getTodayDate,
    pluralizeEvents,
} from '../features/discover/utils/eventUtils'

import '../features/discover/discover.css'

const INITIAL_FORM: SearchFormValues = {
    profileId: MY_PROFILE_ID,
    startLocation: '',
    date: getTodayDate(),
    startTime: '12:00',
    endTime: '20:00',
    budget: 50,
}

const INITIAL_FILTERS: ExtraFilters = {
    freeOnly: false,
    includeUnknownPrice: true,
    indoorOnly: false,
    audience: '',
    language: '',
    timeKnownOnly: false,
    radiusKm: null,
}

// Liczba aktywnych filtrów z panelu (do znaczka przy przycisku „Filtry”)
function countActiveFilters(filters: ExtraFilters): number {
    let count = 0
    if (filters.freeOnly) count++
    if (!filters.includeUnknownPrice) count++
    if (filters.indoorOnly) count++
    if (filters.audience) count++
    if (filters.language) count++
    if (filters.timeKnownOnly) count++
    if (filters.radiusKm !== null) count++
    return count
}

type DiscoverPageProps = {
    onEditProfile?: () => void
    onLogin?: () => void // gość: strona logowania
    onRegister?: () => void // gość: strona rejestracji
}

function DiscoverPage({ onEditProfile = () => {}, onLogin = () => {}, onRegister = () => {} }: DiscoverPageProps) {
    // Wartości zatwierdzone przyciskiem „Znajdź pomysł na dziś”
    const [search, setSearch] = useState<SearchFormValues>(INITIAL_FORM)
    const [mode, setMode] = useState<SearchMode>('match')
    const [filters, setFilters] = useState<ExtraFilters>(INITIAL_FILTERS)
    const [filtersOpen, setFiltersOpen] = useState(false)
    const [selectedCategories, setSelectedCategories] = useState<string[]>([])
    const [coordinates, setCoordinates] = useState<UserCoordinates | null>(null)
    const [view, setView] = useState<ViewMode>('list')
    const [detailsEvent, setDetailsEvent] = useState<Event | null>(null)
    const [sources, setSources] = useState<EventSourceInfo[]>([])

    const resultsRef = useRef<HTMLElement>(null)
    const { isSaved: isSavedLocally, toggleSaved: toggleSavedLocally, savedIds: localSavedIds } = useSavedEvents()

    // Zapisywanie wydarzeń wymaga konta – gość przegląda wszystko, ale przy zapisie
    // widzi niewielki komunikat z możliwością logowania lub rejestracji
    const { status } = useAuth()
    const isLoggedIn = status === 'authenticated'
    const [showAccountPrompt, setShowAccountPrompt] = useState(false)
    const isSaved = (id: string) => isLoggedIn && isSavedLocally(id)
    const toggleSaved = (id: string) => {
        if (isLoggedIn) toggleSavedLocally(id)
        else setShowAccountPrompt(true)
    }
    const savedIds = isLoggedIn ? localSavedIds : []

    const profile = DEMO_PROFILES.find((item) => item.id === search.profileId) ?? DEMO_PROFILES[0]
    const interests = getProfileInterests(profile)

    // ---- Budowanie zapytania do GET /api/events ----
    // Kategorie: wybrane ręcznie mają pierwszeństwo; w trybie „Dopasuj do mnie”
    // bez ręcznego wyboru używamy zainteresowań z profilu.
    let categoryParam: string[] = []
    if (selectedCategories.length > 0) {
        categoryParam = selectedCategories
    } else if (mode === 'match') {
        categoryParam = interests
    }

    const query: EventQuery = {
        from: toIsoWithOffset(search.date, search.startTime),
        to: toIsoWithOffset(search.date, search.endTime),
        category: categoryParam.length > 0 ? categoryParam : undefined,
        maxPrice: search.budget,
        free: filters.freeOnly || undefined,
        includeUnknownPrice: filters.includeUnknownPrice ? undefined : false,
        indoor: filters.indoorOnly || undefined,
        audience: filters.audience || undefined,
        lang: filters.language || undefined,
        timeKnown: filters.timeKnownOnly || undefined,
        lat: coordinates?.lat,
        lng: coordinates?.lng,
        radiusKm: coordinates && filters.radiusKm !== null ? filters.radiusKm : undefined,
    }

    const { events, loading, error, retry } = useEvents(query)

    // W trybie dopasowania najpierw to, co pasuje największej liczbie osób
    const visibleEvents = mode === 'match' ? sortByMatch(events, profile) : events

    // Informacja „skąd mamy dane” (GET /api/events/sources)
    useEffect(() => {
        fetchEventSources()
            .then(setSources)
            .catch(() => setSources([]))
    }, [])

    const handleSearch = (values: SearchFormValues) => {
        setSearch(values)
        resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }

    const resetAllFilters = () => {
        setFilters(INITIAL_FILTERS)
        setSelectedCategories([])
    }

    const closeDetails = useCallback(() => setDetailsEvent(null), [])

    const activeFilterCount = countActiveFilters(filters)
    const dateLabel = new Intl.DateTimeFormat('pl-PL', {
        weekday: 'long',
        day: 'numeric',
        month: 'long',
    }).format(new Date(`${search.date}T12:00:00`))

    // Wyniki: błąd → ładowanie → brak wyników → lista lub mapa
    const renderResults = () => {
        if (error) {
            return (
                <div className="empty-events discover-error">
                    <div className="empty-icon">
                        <CircleAlert size={26} />
                    </div>
                    <h3>Coś poszło nie tak</h3>
                    <p>{error}</p>
                    <button type="button" className="discover-outline-button" onClick={retry}>
                        <RefreshCw size={15} />
                        Spróbuj ponownie
                    </button>
                </div>
            )
        }

        if (loading) return <EventGridSkeleton />

        if (visibleEvents.length === 0) {
            return (
                <div className="empty-events">
                    <div className="empty-icon">
                        <SearchX size={26} />
                    </div>
                    <h3>Nic nie pasuje do tych kryteriów</h3>
                    <p>
                        Spróbuj zmienić godziny, zwiększyć budżet albo zdjąć część filtrów.
                        {mode === 'match' && ' Możesz też przełączyć się na „Odkrywaj wszystko”.'}
                    </p>
                    <div className="discover-empty-actions">
                        {mode === 'match' && (
                            <button type="button" className="submit-button" onClick={() => setMode('all')}>
                                Odkrywaj wszystko
                            </button>
                        )}
                        {(activeFilterCount > 0 || selectedCategories.length > 0) && (
                            <button type="button" className="discover-outline-button" onClick={resetAllFilters}>
                                Wyczyść filtry
                            </button>
                        )}
                    </div>
                </div>
            )
        }

        if (view === 'map') {
            return <MapView events={visibleEvents} onOpenDetails={setDetailsEvent} />
        }

        return (
            <EventGrid
                events={visibleEvents}
                profile={profile}
                isSaved={isSaved}
                onToggleSave={toggleSaved}
                onOpenDetails={setDetailsEvent}
            />
        )
    }

    return (
        <div className="dashboard discover">
            {/* A. NAGŁÓWEK */}
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">
                        <Sparkles size={15} />
                        TWÓJ CZAS, TWOJE MOŻLIWOŚCI
                    </span>

                    <h1>
                        Cześć! Co dziś
                        <br />
                        <span>porobimy?</span>
                    </h1>

                    <p>
                        Gdańsk ma Ci dziś wiele do zaoferowania. Znajdź coś ciekawego i wykorzystaj swój
                        wolny czas!
                    </p>
                </div>

                <div className="welcome-decoration">
                    <div className="decoration-circle circle-one" />
                    <div className="decoration-circle circle-two" />
                    <Sparkles size={76} strokeWidth={1} />
                </div>
            </section>

            {/* B + C. FORMULARZ I ZAINTERESOWANIA */}
            <SearchForm
                profiles={DEMO_PROFILES}
                initialValues={INITIAL_FORM}
                onSearch={handleSearch}
                onEditProfile={onEditProfile}
            />

            {/* D–H. WYNIKI */}
            <section className="recommendations-section" ref={resultsRef}>
                <div className="recommendations-heading">
                    <div>
                        <span className="eyebrow">ODKRYWAJ TRÓJMIASTO</span>
                        <h2>Co ciekawego dzieje się w Gdańsku?</h2>
                        <p>
                            <CalendarDays size={13} /> {dateLabel}, {search.startTime}–{search.endTime} · do{' '}
                            {search.budget} zł · {profile.name}
                            {search.startLocation.trim() && ` · start: ${search.startLocation.trim()}`}
                        </p>
                    </div>
                </div>

                {/* D. TRYB + przycisk filtrów */}
                <div className="discover-toolbar">
                    <SearchModeSwitch mode={mode} onChange={setMode} />

                    <button
                        type="button"
                        className={`discover-filters-toggle ${filtersOpen ? 'open' : ''}`}
                        onClick={() => setFiltersOpen(!filtersOpen)}
                        aria-expanded={filtersOpen}
                        aria-controls="discover-filters"
                    >
                        <SlidersHorizontal size={16} />
                        Filtry
                        {activeFilterCount > 0 && <span className="discover-count">{activeFilterCount}</span>}
                        <ChevronDown size={16} className="discover-chevron" />
                    </button>
                </div>

                <p className="discover-mode-hint">
                    {mode === 'match'
                        ? selectedCategories.length > 0
                            ? 'Wybrane kategorie mają pierwszeństwo przed zainteresowaniami z profilu.'
                            : `Pokazujemy wydarzenia z kategorii: ${interests.map(getCategoryLabel).join(', ') || 'wszystkie'}.`
                        : 'Pokazujemy wszystko, co mieści się w Twoim czasie, budżecie i filtrach.'}
                </p>

                {/* E. FILTRY */}
                {filtersOpen && (
                    <EventFilters
                        filters={filters}
                        onChange={setFilters}
                        onReset={resetAllFilters}
                        budget={search.budget}
                        coordinates={coordinates}
                        onCoordinatesChange={setCoordinates}
                    />
                )}

                {/* F. KATEGORIE */}
                <CategorySelector
                    selected={selectedCategories}
                    interests={interests}
                    onChange={setSelectedCategories}
                />

                {/* G + H. WYNIKI I PRZEŁĄCZNIK WIDOKU */}
                <div className="discover-results-bar">
                    <div>
                        <strong>
                            {loading
                                ? 'Szukamy wydarzeń…'
                                : error
                                  ? 'Brak wyników'
                                  : `Znaleźliśmy ${visibleEvents.length} ${pluralizeEvents(visibleEvents.length)}`}
                        </strong>
                        {savedIds.length > 0 && <span> · zapisane: {savedIds.length}</span>}
                    </div>

                    <ViewSwitcher view={view} onChange={setView} />
                </div>

                {renderResults()}

                {sources.length > 0 && (
                    <p className="discover-sources">
                        <Database size={13} />
                        Dane:{' '}
                        {sources
                            .map(
                                (source) =>
                                    `${source.source.toUpperCase()} (${source.count} ${pluralizeEvents(source.count)}, pobrane ${new Date(
                                        source.lastFetchedAt
                                    ).toLocaleString('pl-PL', { dateStyle: 'short', timeStyle: 'short' })})`
                            )
                            .join(', ')}
                        {USE_DEMO_DATA && <span className="discover-demo-badge">tryb demo – plik lokalny</span>}
                    </p>
                )}
            </section>

            <footer className="dashboard-footer">
                <span>SMARTAPP</span>
                <span>Odkrywaj. Planuj. Korzystaj z życia.</span>
            </footer>

            {showAccountPrompt && !isLoggedIn && (
                <AccountPrompt
                    onLogin={onLogin}
                    onRegister={onRegister}
                    onClose={() => setShowAccountPrompt(false)}
                />
            )}

            {detailsEvent !== null && (
                <EventDetails
                    event={detailsEvent}
                    profile={profile}
                    isSaved={isSaved(detailsEvent.id)}
                    onToggleSave={toggleSaved}
                    onClose={closeDetails}
                />
            )}
        </div>
    )
}

export default DiscoverPage
