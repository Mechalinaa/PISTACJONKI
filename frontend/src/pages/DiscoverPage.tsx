import { useCallback, useEffect, useRef, useState } from 'react'
import {
    CalendarDays,
    ChevronDown,
    CircleAlert,
    CloudOff,
    Database,
    Info,
    RefreshCw,
    Search,
    SearchX,
    SlidersHorizontal,
    Umbrella,
    UserRound,
    Users,
} from 'lucide-react'

import SearchForm from '../features/discover/components/SearchForm'
import SearchModeSwitch from '../features/discover/components/SearchModeSwitch'
import EventFilters from '../features/discover/components/EventFilters'
import CategorySelector from '../features/discover/components/CategorySelector'
import EventGrid, { EventGridSkeleton } from '../features/discover/components/EventGrid'
import MapView from '../features/discover/components/MapView'
import EventDetails from '../features/discover/components/EventDetails'
import SaveAsPreferences from '../features/discover/components/SaveAsPreferences'

import { useEvents } from '../features/discover/hooks/useEvents'
import { useRecommendationProfile, useSearchProfileOptions } from '../features/discover/hooks/useSearchProfiles'
import { SELF_OPTION_ID } from '../features/discover/utils/profileMapping'
import { hasInterests, matchEvents, searchEvents } from '../features/discover/utils/matching'
import type { MatchResult } from '../features/discover/utils/matching'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import type { PlanKind } from '../features/discover/hooks/useSavedEvents'
import { fitsBudget, filterByRadius, highestKnownPrice, isPriceUnknown } from '../features/discover/utils/filtering'
import { districtSuggestions, fetchDistricts, resolveStartPoint } from '../features/discover/utils/districts'
import type { StartPoint } from '../features/discover/utils/districts'
import { useApiData } from '../hooks/useApiData'
import { fetchEventSources } from '../services/eventsService'
import { useAuth } from '../features/auth/useAuth'
import AccountPrompt from '../features/auth/components/AccountPrompt'
import { API_BASE_URL, USE_DEMO_DATA } from '../services/apiConfig'
import type {
    Event,
    EventQuery,
    EventSourceInfo,
    ExtraFilters,
    SearchFormValues,
    SearchMode,
    ViewMode,
} from '../features/discover/types/event'
import {
    toIsoWithOffset,
    getTodayDate,
    describeFallbackDay,
} from '../features/discover/utils/eventUtils'
import { useTranslation } from 'react-i18next'
import { localeTag } from '../i18n'

import '../features/discover/discover.css'

// Domyślne wartości wyszukiwania (nie dane użytkownika). profileId '' = profil własny zalogowanej osoby.
const INITIAL_FORM: SearchFormValues = {
    profileId: '',
    startLocation: '',
    date: getTodayDate(),
    startTime: '12:00',
    endTime: '20:00',
}

// Budżet startowy (na osobę). Infinity = „każda cena” – zostaje na górze zakresu, gdy zakres rośnie.
const INITIAL_BUDGET = 50

const INITIAL_FILTERS: ExtraFilters = {
    freeOnly: false,
    includeUnknownPrice: true,
    audience: '',
    timeKnownOnly: false,
    radiusKm: null,
}

// Backend zwraca maksymalnie 500 wydarzeń na zapytanie (docs/EVENTS_API.md)
const MAX_RESULTS = 500

// Liczba aktywnych filtrów z panelu (do znaczka przy przycisku „Filtry”)
function countActiveFilters(filters: ExtraFilters): number {
    let count = 0
    if (filters.freeOnly) count++
    if (!filters.includeUnknownPrice) count++
    if (filters.audience) count++
    if (filters.timeKnownOnly) count++
    if (filters.radiusKm !== null) count++
    return count
}

type DiscoverPageProps = {
    // 'list' = zakładka Odkrywaj, 'map' = zakładka Mapa (tylko po zalogowaniu).
    // App renderuje TEN SAM komponent w obu zakładkach, więc kryteria i pobrane wydarzenia są wspólne:
    // przejście Odkrywaj ↔ Mapa nie pobiera danych ponownie.
    view?: ViewMode
    onEditProfile?: () => void
    onLogin?: () => void // gość: strona logowania
    onRegister?: () => void // gość: strona rejestracji
    // 'day' = Zaplanuj swój dzień, 'planB' = Plan B na deszcz: tylko wydarzenia indoor=true (filtr backendu)
    // i osobna lista zapisanych wydarzeń – niezależna od Planu dnia
    variant?: PlanKind
}

function DiscoverPage({
    view = 'list',
    onEditProfile = () => {},
    onLogin = () => {},
    onRegister = () => {},
    variant = 'day',
}: DiscoverPageProps) {
    const { t } = useTranslation()
    const isPlanB = variant === 'planB'
    // Wartości zatwierdzone przyciskiem „Znajdź pomysł na dziś”
    // ?dla=<id opcji> – np. „Znajdź wydarzenia dla grupy” w zakładce Grupy
    const [initialForm] = useState<SearchFormValues>(() => ({
        ...INITIAL_FORM,
        profileId: new URLSearchParams(window.location.search).get('dla') ?? '',
    }))
    const [search, setSearch] = useState<SearchFormValues>(initialForm)
    const [mode, setMode] = useState<SearchMode>('match')
    const [filters, setFilters] = useState<ExtraFilters>(INITIAL_FILTERS)
    const [filtersOpen, setFiltersOpen] = useState(false)
    // Tylko tryb „Odkrywaj wszystko”: ręczne kategorie i wyszukiwanie tekstowe
    const [selectedCategories, setSelectedCategories] = useState<string[]>([])
    const [textQuery, setTextQuery] = useState('')
    // Punkt startu: lokalizacja urządzenia albo dzielnica (wpisana w „Skąd wyruszasz?” lub wybrana w filtrach)
    const [origin, setOrigin] = useState<StartPoint | null>(null)
    const [locationError, setLocationError] = useState('')
    // Wybór użytkownika na suwaku; stosowany budżet jest dodatkowo przycinany do zakresu (patrz niżej)
    const [budgetChoice, setBudgetChoice] = useState(INITIAL_BUDGET)
    const [detailsEvent, setDetailsEvent] = useState<Event | null>(null)
    const [sources, setSources] = useState<EventSourceInfo[]>([])

    const resultsRef = useRef<HTMLElement>(null)

    // Zapisywanie wydarzeń wymaga konta – gość przegląda wszystko, ale przy zapisie
    // widzi niewielki komunikat z możliwością logowania lub rejestracji
    const { status, me } = useAuth()
    const isLoggedIn = status === 'authenticated'
    // Zapisy osobno dla każdego konta (inna osoba na tym urządzeniu nie widzi cudzych)
    const {
        isSaved: isSavedLocally,
        toggleSaved: toggleSavedLocally,
        savedIds: localSavedIds,
    } = useSavedEvents(isLoggedIn && me ? me.id : null, variant)
    // Komunikat dla gościa: 'save' = zapis wydarzenia, 'match' = dopasowanie do profilu
    const [accountPrompt, setAccountPrompt] = useState<'save' | 'match' | null>(null)
    const isSaved = (id: string) => isLoggedIn && isSavedLocally(id)
    const toggleSaved = (id: string) => {
        if (isLoggedIn) toggleSavedLocally(id)
        else setAccountPrompt('save')
    }
    const savedIds = isLoggedIn ? localSavedIds : []

    // ---- Tryb: gość nie ma profilu, więc zawsze „Odkrywaj wszystko” ----
    const effectiveMode: SearchMode = isLoggedIn ? mode : 'all'
    const isMatchMode = effectiveMode === 'match'
    const handleModeChange = (next: SearchMode) => {
        if (next === 'match' && !isLoggedIn) setAccountPrompt('match')
        else setMode(next)
    }

    // ---- Dla kogo: profil połączony z prawdziwego konta (POST /api/profiles/combined) ----
    const profileOptions = useSearchProfileOptions()
    const profileOptionId = isLoggedIn ? search.profileId || SELF_OPTION_ID : null
    const recommendation = useRecommendationProfile(profileOptionId)
    const combined = recommendation.profile
    const isGroup = recommendation.type === 'group'
    const profileLabel = profileOptions.options.find((option) => option.id === profileOptionId)?.label

    // Słownik dzielnic (GET /api/districts) – punkt startu bez zewnętrznego geokodera
    const districts = useApiData('discover-districts', fetchDistricts).data ?? []

    // ---- Zapytanie do GET /api/events ----
    // Wszystkie kryteria OPRÓCZ budżetu i promienia: te dwa liczymy w przeglądarce na pełnym zbiorze,
    // bo maksimum suwaka ma wynikać z wydarzeń spełniających pozostałe kryteria (bez budżetu).
    // Punkt startu wysyłamy – backend dolicza distanceKm (null, gdy wydarzenie nie ma współrzędnych).
    // Kategorie tylko w „Odkrywaj wszystko” – w „Dopasuj do mnie” decyduje profil (patrz matchEvents).
    const query: EventQuery = {
        from: toIsoWithOffset(search.date, search.startTime),
        to: toIsoWithOffset(search.date, search.endTime),
        category: !isMatchMode && selectedCategories.length > 0 ? selectedCategories : undefined,
        free: filters.freeOnly || undefined,
        audience: filters.audience || undefined,
        timeKnown: filters.timeKnownOnly || undefined,
        lat: origin?.lat,
        lng: origin?.lng,
        // Plan B: tylko potwierdzone pod dachem (indoor=true ze źródła lub słownika miejsc); null i false odpadają
        indoor: isPlanB || undefined,
        limit: MAX_RESULTS,
    }

    const { events, loading, error, retry, offlineDemo, offlineReason } = useEvents(query)

    // ---- Wyniki: kryteria trybu → odległość → (maksimum suwaka) → budżet ----
    // 1. Kryteria trybu
    let matchResult: MatchResult | null = null
    let criteriaEvents: Event[]
    // Wariant awaryjny: nic nie pasuje do zainteresowań, ale są wydarzenia spełniające pozostałe filtry
    // (data, godziny, miejsce, budżet itd. – te nadal obowiązują niżej). Pokazujemy je z wyraźną informacją.
    let interestFallback = false
    if (isMatchMode) {
        matchResult = combined && hasInterests(combined) ? matchEvents(events, combined) : null
        // Także profil bez zainteresowań: pokazujemy wydarzenia zgodne z filtrami zamiast pustej listy
        if (combined && (matchResult?.events.length ?? 0) === 0 && events.length > 0) {
            interestFallback = true
            criteriaEvents = events
        } else {
            criteriaEvents = matchResult?.events ?? []
        }
    } else {
        // Wyszukiwanie tekstowe na pełnym zbiorze z backendu dla wybranego czasu i filtrów
        criteriaEvents = searchEvents(events, textQuery)
    }

    // 2. Promień – tylko wydarzenia z wiarygodnymi współrzędnymi; bez promienia nikogo nie pomijamy
    const radius =
        origin && filters.radiusKm !== null ? filterByRadius(criteriaEvents, origin, filters.radiusKm) : null
    const locatedEvents = radius ? radius.events : criteriaEvents
    const coordinateStats = {
        withCoordinates: criteriaEvents.filter((e) => e.venue.lat !== null && e.venue.lng !== null).length,
        total: criteriaEvents.length,
    }

    // 3. Zakres suwaka: najwyższa znana cena wśród wydarzeń spełniających wszystko poza budżetem
    const budgetMax = highestKnownPrice(locatedEvents)
    // 4. Budżet: wybór z suwaka przycięty do zakresu, a w „Dopasuj do mnie” także do limitu z profilu
    const profileBudget = isMatchMode ? (combined?.maxBudgetPerPerson ?? null) : null
    const sliderBudget = budgetMax === null ? Infinity : Math.min(budgetChoice, budgetMax)
    const budget = profileBudget !== null ? Math.min(sliderBudget, profileBudget) : sliderBudget
    const visibleEvents = locatedEvents.filter((e) => fitsBudget(e, budget, filters.includeUnknownPrice))
    const unknownPriceCount = visibleEvents.filter(isPriceUnknown).length
    const budgetLimits = budgetMax !== null && budget < budgetMax
    const budgetLabel =
        budgetMax === null
            ? t('searchForm.budgetNoLimit')
            : budgetMax === 0
              ? t('savePrefs.freeOnly')
              : budgetLimits
                ? t('searchForm.budgetUpTo', { amount: budget })
                : t('discover.anyPrice')
    const handleBudgetChange = (value: number) => {
        // Przesunięcie na koniec zakresu = „każda cena”: zostaje na końcu także po poszerzeniu zakresu
        setBudgetChoice(budgetMax !== null && value >= budgetMax ? Infinity : value)
    }

    const profileLoading = isMatchMode && recommendation.loading
    const busy = loading || profileLoading
    const noInterests = isMatchMode && combined !== null && !hasInterests(combined) && !interestFallback
    const hitLimit = !loading && events.length >= MAX_RESULTS

    // Wyniki zastępcze z backendu: w wybranym terminie nic nie było (docs/EVENTS_API.md §3)
    const fallbackDay =
        !busy && !error && visibleEvents.length > 0 && events[0]?.fallback === true
            ? describeFallbackDay(events, query.to)
            : null

    // Potrzeby z profilu: z odpowiednikiem w danych (sprawdzamy) i bez (tylko przypominamy)
    const checkedNeeds = isMatchMode && combined ? combined.needs.filter((need) => need.matchable) : []
    const unmatchableNeeds = isMatchMode && combined ? combined.needs.filter((need) => !need.matchable) : []

    // Informacja „skąd mamy dane” (GET /api/events/sources)
    useEffect(() => {
        fetchEventSources()
            .then(setSources)
            .catch(() => setSources([]))
    }, [])

    const handleSearch = (values: SearchFormValues) => {
        setSearch(values)
        // „Skąd wyruszasz?” → punkt startu z listy dzielnic (bez zgadywania)
        const place = values.startLocation.trim()
        if (place) {
            const point = resolveStartPoint(place, districts)
            if (point) {
                setOrigin(point)
                setLocationError('')
            } else {
                setLocationError(
                    districts.length === 0
                        ? t('discover.noDistricts')
                        : t('discover.unknownPlace', { place })
                )
            }
        } else {
            setLocationError('')
            if (origin?.source === 'district') setOrigin(null)
        }
        resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }

    const resetAllFilters = () => {
        setFilters(INITIAL_FILTERS)
        setSelectedCategories([])
        setTextQuery('')
    }

    const closeDetails = useCallback(() => setDetailsEvent(null), [])

    const activeFilterCount = countActiveFilters(filters)
    const dateLabel = new Intl.DateTimeFormat(localeTag(), {
        weekday: 'long',
        day: 'numeric',
        month: 'long',
    }).format(new Date(`${search.date}T12:00:00`))

    const emptyState = (title: string, text: string, actions: React.ReactNode, icon = <SearchX size={26} />) => (
        <div className="empty-events">
            <div className="empty-icon">{icon}</div>
            <h3>{title}</h3>
            <p>{text}</p>
            <div className="discover-empty-actions">{actions}</div>
        </div>
    )

    const switchToAllButton = (
        <button type="button" className="submit-button" onClick={() => setMode('all')}>
            {t('search.discoverAll')}
        </button>
    )

    // Wyniki: błąd → ładowanie → stany trybu „Dopasuj do mnie” → brak wyników → lista lub mapa
    const renderResults = () => {
        if (error) {
            return (
                <div className="empty-events discover-error">
                    <div className="empty-icon">
                        <CircleAlert size={26} />
                    </div>
                    <h3>{t('discover.somethingWrong')}</h3>
                    <p>{error}</p>
                    <button type="button" className="discover-outline-button" onClick={retry}>
                        <RefreshCw size={15} />
                        {t('common.retry')}
                    </button>
                </div>
            )
        }

        if (busy) return <EventGridSkeleton />

        if (isMatchMode && recommendation.error) {
            return emptyState(
                t('discover.profileFailedTitle'),
                t('discover.profileFailedText'),
                <>
                    <button type="button" className="discover-outline-button" onClick={recommendation.reload}>
                        <RefreshCw size={15} />
                        {t('common.retry')}
                    </button>
                    {switchToAllButton}
                </>,
                <CircleAlert size={26} />
            )
        }

        if (noInterests) {
            return emptyState(
                isGroup ? t('discover.noInterestsGroup') : t('discover.noInterestsProfile'),
                t('discover.noInterestsText'),
                <>
                    <button type="button" className="discover-outline-button" onClick={onEditProfile}>
                        <UserRound size={15} />
                        {t('discover.completeProfile')}
                    </button>
                    {switchToAllButton}
                </>,
                <UserRound size={26} />
            )
        }

        if (visibleEvents.length === 0) {
            if (isPlanB) {
                return emptyState(
                    t('discover.noIndoorTitle'),
                    t('discover.noIndoorText'),
                    (activeFilterCount > 0 || selectedCategories.length > 0 || textQuery.trim()) && (
                        <button type="button" className="discover-outline-button" onClick={resetAllFilters}>
                            {t('filters.reset')}
                        </button>
                    ),
                    <Umbrella size={26} />
                )
            }
            if (isMatchMode) {
                return emptyState(
                    t('discover.noMatchTitle'),
                    t('discover.noMatchText') +
                        (matchResult && matchResult.excludedByNeeds > 0
                            ? ` ${t('discover.excludedByNeeds', { count: matchResult.excludedByNeeds })}`
                            : ''),
                    switchToAllButton
                )
            }
            return emptyState(
                t('discover.nothingTitle'),
                textQuery.trim()
                    ? t('discover.nothingForQuery', { query: textQuery.trim() })
                    : t('discover.nothingText'),
                (activeFilterCount > 0 || selectedCategories.length > 0 || textQuery.trim()) && (
                    <button type="button" className="discover-outline-button" onClick={resetAllFilters}>
                        {t('filters.reset')}
                    </button>
                )
            )
        }

        if (view === 'map') {
            return <MapView events={visibleEvents} onOpenDetails={setDetailsEvent} origin={origin} />
        }

        return (
            <EventGrid
                events={visibleEvents}
                matches={matchResult?.matches ?? null}
                isGroup={isGroup}
                isSaved={isSaved}
                onToggleSave={toggleSaved}
                onOpenDetails={setDetailsEvent}
                planB={isPlanB}
            />
        )
    }

    let modeHint: string
    if (isMatchMode) {
        if (recommendation.loading) modeHint = t('interests.loading')
        else if (combined && hasInterests(combined)) {
            modeHint = t('discover.modeMatch', { list: combined.interests.all.map((interest) => interest.name).join(', ') })
            if (combined.preferences.length > 0) {
                modeHint += ` ${t('discover.modePreferences', { list: combined.preferences.map((p) => p.name).join(', ') })}`
            }
        } else modeHint = ''
    } else {
        modeHint = isLoggedIn
            ? t('discover.modeAll')
            : t('discover.modeAllGuest')
    }

    return (
        <div className="dashboard discover">
            {/* A. NAGŁÓWEK */}
            {/* A. NAGŁÓWEK – krótki; przy wyszukiwaniu dla grupy wyraźnie pokazujemy, dla której */}
            <h1 className="planner-title">{isPlanB ? t('discover.planBTitle') : t('searchForm.title')}</h1>
            {isMatchMode && isGroup && profileLabel && (
                <p className="planner-group" role="status">
                    <Users size={20} aria-hidden="true" />
                    {t('discover.forGroup')} <strong>{profileLabel}</strong>
                </p>
            )}

            {/* B + C. FORMULARZ I ZAINTERESOWANIA */}
            <SearchForm
                options={profileOptions.options}
                optionsLoading={profileOptions.loading}
                isGuest={!isLoggedIn}
                initialValues={initialForm}
                onSearch={handleSearch}
                budget={budget === Infinity ? (budgetMax ?? 0) : budget}
                budgetMax={budgetMax}
                budgetBaseCount={locatedEvents.length}
                budgetNote={
                    profileBudget !== null && budgetMax !== null && profileBudget < budgetMax
                        ? t('discover.profileLimit', { amount: profileBudget })
                        : null
                }
                onBudgetChange={handleBudgetChange}
                locationSuggestions={districtSuggestions(districts)}
                locationError={locationError}
                onEditProfile={onEditProfile}
                onLogin={onLogin}
                submitLabel={isPlanB ? t('discover.generatePlanB') : undefined}
            />

            {/* D–H. WYNIKI */}
            <section className="recommendations-section" ref={resultsRef}>
                <div className="recommendations-heading">
                    <div>
                        <span className="eyebrow">{isPlanB ? t('discover.eyebrowPlanB') : t('discover.eyebrow')}</span>
                        <h2>{isPlanB ? t('discover.headingPlanB') : t('discover.heading')}</h2>
                        <p>
                            <CalendarDays size={13} /> {dateLabel}, {search.startTime}–{search.endTime} · {t('discover.budget')}{' '}
                            {budgetLabel}
                            {isMatchMode && profileLabel && ` · ${t('discover.for', { name: profileLabel })}`}
                            {origin && ` · ${t('discover.start', { label: origin.label })}`}
                            {radius && ` · ${t('discover.upToKm', { km: filters.radiusKm })}`}
                        </p>
                    </div>
                </div>

                {/* D. TRYB + przycisk filtrów */}
                <div className="discover-toolbar">
                    <SearchModeSwitch mode={effectiveMode} onChange={handleModeChange} />

                    <button
                        type="button"
                        className={`discover-filters-toggle ${filtersOpen ? 'open' : ''}`}
                        onClick={() => setFiltersOpen(!filtersOpen)}
                        aria-expanded={filtersOpen}
                        aria-controls="discover-filters"
                    >
                        <SlidersHorizontal size={16} />
                        {t('preferences.filters')}
                        {activeFilterCount > 0 && <span className="discover-count">{activeFilterCount}</span>}
                        <ChevronDown size={16} className="discover-chevron" />
                    </button>
                </div>

                {modeHint && <p className="discover-mode-hint">{modeHint}</p>}

                {/* E. FILTRY (wspólne dla obu trybów – widoczne = stosowane) */}
                {filtersOpen && (
                    <EventFilters
                        filters={filters}
                        onChange={setFilters}
                        onReset={resetAllFilters}
                        budgetLabel={budgetLabel}
                        origin={origin}
                        onOriginChange={setOrigin}
                        districts={districts}
                        coordinateStats={coordinateStats}
                    />
                )}

                {/* F. WYSZUKIWANIE I KATEGORIE – tylko „Odkrywaj wszystko” */}
                {!isMatchMode && (
                    <>
                        <label className="discover-search">
                            <Search size={17} />
                            <input
                                type="search"
                                value={textQuery}
                                onChange={(e) => setTextQuery(e.target.value)}
                                placeholder={t('discover.searchPlaceholder')}
                                aria-label={t('home.searchEvents')}
                            />
                        </label>

                        <CategorySelector selected={selectedCategories} onChange={setSelectedCategories} />
                    </>
                )}

                {/* G + H. WYNIKI I PRZEŁĄCZNIK WIDOKU */}
                <div className="discover-results-bar">
                    <div>
                        <strong>
                            {busy
                                ? t('discover.searching')
                                : error
                                  ? t('discover.noResults')
                                  : isMatchMode && (noInterests || recommendation.error)
                                    ? t('discover.noMatch')
                                    : isMatchMode && interestFallback
                                    ? t('discover.matchingFilters', { events: t('events.count', { count: visibleEvents.length }) })
                                    : isMatchMode
                                    ? t('discover.matched', { events: t('events.count', { count: visibleEvents.length }) })
                                    : t('searchPage.found', { count: visibleEvents.length })}
                        </strong>
                        {isMatchMode && !busy && !error && combined && hasInterests(combined) && (
                            <span> · {t('discover.ofTotal', { count: events.length })}</span>
                        )}
                        {savedIds.length > 0 && (
                            <span>
                                {' '}
                                · {isPlanB ? t('discover.inPlanB') : t('discover.saved')}: {savedIds.length}
                            </span>
                        )}
                    </div>

                    {/* Świadomy zapis bieżących filtrów do profilu – nigdy automatycznie */}
                    {isLoggedIn && !isMatchMode && (
                        <SaveAsPreferences
                            categories={selectedCategories}
                            budget={budgetChoice !== INITIAL_BUDGET && budget !== Infinity ? budget : null}
                            freeOnly={filters.freeOnly}
                        />
                    )}
                </div>

                {offlineDemo && !loading && (
                    <div className="discover-notice offline" role="status">
                        <CloudOff size={17} />
                        <span>
                            {offlineReason === 'cors'
                                ? t('discover.offlineCors')
                                : t('discover.offline')}{' '}
                            {t('discover.offlineDemo')}{' '}
                            <button type="button" className="text-button" onClick={retry}>
                                {t('common.retry')}
                            </button>
                            {/* Szczegóły tylko w trybie deweloperskim (npm run dev) */}
                            {import.meta.env.DEV && (
                                <small className="discover-notice-details">
                                    {offlineReason === 'cors'
                                        ? t('discover.devCors', { server: API_BASE_URL, page: window.location.origin })
                                        : t('discover.devOffline', { server: API_BASE_URL })}
                                </small>
                            )}
                        </span>
                    </div>
                )}

                {!busy && checkedNeeds.length > 0 && (
                    <div className="discover-notice offline" role="status">
                        <Info size={17} />
                        <span>
                            {t('discover.checkedNeeds', { list: checkedNeeds.map((need) => need.name).join(', ') })}
                        </span>
                    </div>
                )}

                {!busy && unmatchableNeeds.length > 0 && (
                    <div className="discover-notice offline" role="status">
                        <Info size={17} />
                        <span>
                            {t('discover.unmatchableNeeds', { list: unmatchableNeeds.map((need) => need.name).join(', ') })}
                        </span>
                    </div>
                )}

                {fallbackDay && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            {isPlanB ? t('discover.fallbackIndoor') : t('discover.fallback')}{' '}
                            <strong>{fallbackDay}</strong>.
                        </span>
                    </div>
                )}

                {!busy && !error && radius && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            {t('discover.radius', { km: filters.radiusKm, label: origin?.label })}{' '}
                            {radius.withoutCoordinates > 0 &&
                                t('discover.skippedNoCoords', { events: t('events.count', { count: radius.withoutCoordinates }) })}
                        </span>
                    </div>
                )}

                {!busy && !error && unknownPriceCount > 0 && budgetLimits && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            {t('discover.unknownPrice', { count: unknownPriceCount })}
                        </span>
                    </div>
                )}

                {hitLimit && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            {t('discover.hitLimit', { max: MAX_RESULTS })}
                        </span>
                    </div>
                )}

                {interestFallback && !busy && !error && visibleEvents.length > 0 && (
                    <div className="discover-notice fallback" role="status">
                        <Info size={17} />
                        <span>
                            <strong>
                                {combined && hasInterests(combined)
                                    ? isGroup
                                        ? t('discover.fallbackGroup')
                                        : t('discover.fallbackYours')
                                    : t('discover.fallbackNoInterests')}
                            </strong>{' '}
                            {isPlanB ? t('discover.showingOtherIndoor') : t('discover.showingOther')}
                        </span>
                    </div>
                )}

                {renderResults()}

                {sources.length > 0 && (
                    <p className="discover-sources">
                        <Database size={13} />
                        {t('discover.data')}{' '}
                        {sources
                            .map(
                                (source) =>
                                    `${source.name ?? source.source.toUpperCase()} (${t('discover.sourceInfo', {
                                        events: t('events.count', { count: source.count }),
                                        date: new Date(source.lastFetchedAt).toLocaleString(localeTag(), { dateStyle: 'short', timeStyle: 'short' }),
                                    })})`
                            )
                            .join(', ')}
                        {(USE_DEMO_DATA || offlineDemo) && (
                            <span className="discover-demo-badge">{t('discover.demoBadge')}</span>
                        )}
                    </p>
                )}
            </section>

            <footer className="dashboard-footer">
                <span>GdańskSięDzieje</span>
                <span>{t('discover.tagline')}</span>
            </footer>

            {accountPrompt && !isLoggedIn && (
                <AccountPrompt
                    onLogin={onLogin}
                    onRegister={onRegister}
                    onClose={() => setAccountPrompt(null)}
                    {...(accountPrompt === 'match'
                        ? {
                              title: t('discover.matchPromptTitle'),
                              message: t('discover.matchPromptText'),
                          }
                        : {})}
                />
            )}

            {detailsEvent !== null && (
                <EventDetails
                    event={detailsEvent}
                    match={matchResult?.matches.get(detailsEvent.id) ?? null}
                    isGroup={isGroup}
                    isSaved={isSaved(detailsEvent.id)}
                    onToggleSave={toggleSaved}
                    onClose={closeDetails}
                    planB={isPlanB}
                />
            )}
        </div>
    )
}

export default DiscoverPage
