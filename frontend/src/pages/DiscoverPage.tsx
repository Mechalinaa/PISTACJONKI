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
    pluralizeEvents,
} from '../features/discover/utils/eventUtils'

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
            ? 'bez limitu'
            : budgetMax === 0
              ? 'tylko bezpłatne'
              : budgetLimits
                ? `do ${budget} zł`
                : 'każda cena'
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
                        ? 'Lista dzielnic jest niedostępna – użyj lokalizacji urządzenia w Filtrach.'
                        : `Nie znamy miejsca „${place}”. Wybierz dzielnicę Gdańska z podpowiedzi.`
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
    const dateLabel = new Intl.DateTimeFormat('pl-PL', {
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
            Odkrywaj wszystko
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
                    <h3>Coś poszło nie tak</h3>
                    <p>{error}</p>
                    <button type="button" className="discover-outline-button" onClick={retry}>
                        <RefreshCw size={15} />
                        Spróbuj ponownie
                    </button>
                </div>
            )
        }

        if (busy) return <EventGridSkeleton />

        if (isMatchMode && recommendation.error) {
            return emptyState(
                'Nie udało się wczytać profilu',
                'Bez profilu nie możemy dopasować wydarzeń. Spróbuj ponownie albo przeglądaj wszystkie wydarzenia.',
                <>
                    <button type="button" className="discover-outline-button" onClick={recommendation.reload}>
                        <RefreshCw size={15} />
                        Spróbuj ponownie
                    </button>
                    {switchToAllButton}
                </>,
                <CircleAlert size={26} />
            )
        }

        if (noInterests) {
            return emptyState(
                isGroup ? 'Nikt w grupie nie ma jeszcze zainteresowań' : 'Profil nie ma jeszcze zainteresowań',
                'Dopasowanie opiera się na zainteresowaniach z profilu. Uzupełnij je, a pokażemy pasujące wydarzenia.',
                <>
                    <button type="button" className="discover-outline-button" onClick={onEditProfile}>
                        <UserRound size={15} />
                        Uzupełnij profil
                    </button>
                    {switchToAllButton}
                </>,
                <UserRound size={26} />
            )
        }

        if (visibleEvents.length === 0) {
            if (isPlanB) {
                return emptyState(
                    'Brak propozycji pod dachem',
                    'W wybranym terminie nie znaleźliśmy wydarzeń odbywających się wewnątrz budynków. ' +
                        'Zmień datę lub godziny, zwiększ budżet albo zdejmij część filtrów.',
                    (activeFilterCount > 0 || selectedCategories.length > 0 || textQuery.trim()) && (
                        <button type="button" className="discover-outline-button" onClick={resetAllFilters}>
                            Wyczyść filtry
                        </button>
                    ),
                    <Umbrella size={26} />
                )
            }
            if (isMatchMode) {
                return emptyState(
                    'Nie znaleźliśmy wydarzeń pasujących do Twojego profilu',
                    'Spróbuj zmienić datę, godziny, budżet lub preferencje w profilu.' +
                        (matchResult && matchResult.excludedByNeeds > 0
                            ? ` ${matchResult.excludedByNeeds} wydarzeń pominęliśmy, bo dane źródła wykluczają Twoje potrzeby.`
                            : ''),
                    switchToAllButton
                )
            }
            return emptyState(
                'Nic nie pasuje do tych kryteriów',
                textQuery.trim()
                    ? `Brak wydarzeń dla „${textQuery.trim()}” w wybranym czasie. Spróbuj innych słów albo zmień datę.`
                    : 'Spróbuj zmienić godziny, zwiększyć budżet albo zdjąć część filtrów.',
                (activeFilterCount > 0 || selectedCategories.length > 0 || textQuery.trim()) && (
                    <button type="button" className="discover-outline-button" onClick={resetAllFilters}>
                        Wyczyść filtry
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
        if (recommendation.loading) modeHint = 'Wczytuję profil…'
        else if (combined && hasInterests(combined)) {
            modeHint = `Pokazujemy tylko wydarzenia pasujące do zainteresowań: ${combined.interests.all
                .map((interest) => interest.name)
                .join(', ')}.`
            if (combined.preferences.length > 0) {
                modeHint += ` Preferencje (${combined.preferences.map((p) => p.name).join(', ')}) ustalają kolejność.`
            }
        } else modeHint = ''
    } else {
        modeHint = isLoggedIn
            ? 'Wszystkie wydarzenia z wybranego czasu i budżetu – bez dopasowania do profilu.'
            : 'Wszystkie wydarzenia z wybranego czasu i budżetu. Zaloguj się, aby dopasować je do swoich zainteresowań.'
    }

    return (
        <div className="dashboard discover">
            {/* A. NAGŁÓWEK */}
            {/* A. NAGŁÓWEK – krótki; przy wyszukiwaniu dla grupy wyraźnie pokazujemy, dla której */}
            <h1 className="planner-title">{isPlanB ? 'Plan B – na deszczowy dzień' : 'Zaplanuj swój dzień'}</h1>
            {isPlanB && (
                <p className="discover-mode-hint">
                    Przygotuj z wyprzedzeniem alternatywny plan: tylko wydarzenia wewnątrz budynków (muzea, wystawy,
                    warsztaty, kino). Plan B jest niezależny od Twojego Planu dnia.
                </p>
            )}
            {isMatchMode && isGroup && profileLabel && (
                <p className="planner-group" role="status">
                    <Users size={20} aria-hidden="true" />
                    Wydarzenia dla grupy: <strong>{profileLabel}</strong>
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
                        ? `Limit z profilu: ${profileBudget} zł.`
                        : null
                }
                onBudgetChange={handleBudgetChange}
                locationSuggestions={districtSuggestions(districts)}
                locationError={locationError}
                onEditProfile={onEditProfile}
                onLogin={onLogin}
                submitLabel={isPlanB ? 'Wygeneruj Plan B' : undefined}
            />

            {/* D–H. WYNIKI */}
            <section className="recommendations-section" ref={resultsRef}>
                <div className="recommendations-heading">
                    <div>
                        <span className="eyebrow">{isPlanB ? 'PLAN B · POD DACHEM' : 'ODKRYWAJ TRÓJMIASTO'}</span>
                        <h2>{isPlanB ? 'Co robić w Gdańsku, gdy pada?' : 'Co ciekawego dzieje się w Gdańsku?'}</h2>
                        <p>
                            <CalendarDays size={13} /> {dateLabel}, {search.startTime}–{search.endTime} · budżet:{' '}
                            {budgetLabel}
                            {isMatchMode && profileLabel && ` · dla: ${profileLabel}`}
                            {origin && ` · start: ${origin.label}`}
                            {radius && ` · do ${filters.radiusKm} km`}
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
                        Filtry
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
                                placeholder="Szukaj w tytule, opisie, miejscu i organizatorze, np. „koncert jazzowy”"
                                aria-label="Szukaj wydarzeń"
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
                                ? 'Szukamy wydarzeń…'
                                : error
                                  ? 'Brak wyników'
                                  : isMatchMode && (noInterests || recommendation.error)
                                    ? 'Brak dopasowania'
                                    : isMatchMode && interestFallback
                                    ? `Zgodne z filtrami: ${visibleEvents.length} ${pluralizeEvents(visibleEvents.length)}`
                                    : isMatchMode
                                    ? `Dopasowane: ${visibleEvents.length} ${pluralizeEvents(visibleEvents.length)}`
                                    : `Znaleźliśmy ${visibleEvents.length} ${pluralizeEvents(visibleEvents.length)}`}
                        </strong>
                        {isMatchMode && !busy && !error && combined && hasInterests(combined) && (
                            <span> · z {events.length} w wybranym czasie</span>
                        )}
                        {savedIds.length > 0 && (
                            <span>
                                {' '}
                                · {isPlanB ? 'w Planie B' : 'zapisane'}: {savedIds.length}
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
                                ? 'Serwer odpowiada, ale przeglądarka zablokowała połączenie (CORS)'
                                : 'Brak połączenia z serwerem'}{' '}
                            – pokazujemy przykładowe wydarzenia z lokalnego pliku (tryb demo).{' '}
                            <button type="button" className="text-button" onClick={retry}>
                                Spróbuj ponownie
                            </button>
                            {/* Szczegóły tylko w trybie deweloperskim (npm run dev) */}
                            {import.meta.env.DEV && (
                                <small className="discover-notice-details">
                                    {offlineReason === 'cors'
                                        ? `Serwer: ${API_BASE_URL} · strona: ${window.location.origin}. Dodaj adres strony do app.cors.allowed-origins w backendzie albo otwórz aplikację pod adresem, który backend dopuszcza.`
                                        : `Serwer: ${API_BASE_URL}. Sprawdź, czy backend działa i czy VITE_API_URL w frontend/.env.local wskazuje poprawny adres.`}
                                </small>
                            )}
                        </span>
                    </div>
                )}

                {!busy && checkedNeeds.length > 0 && (
                    <div className="discover-notice offline" role="status">
                        <Info size={17} />
                        <span>
                            Potrzeby z profilu ({checkedNeeds.map((need) => need.name).join(', ')}): źródła wydarzeń
                            zwykle nie podają danych o dostępności, więc nie możemy ich potwierdzić. Pomijamy tylko
                            wydarzenia, przy których dane jednoznacznie je wykluczają – przy pozostałych pokazujemy
                            ostrzeżenie.
                        </span>
                    </div>
                )}

                {!busy && unmatchableNeeds.length > 0 && (
                    <div className="discover-notice offline" role="status">
                        <Info size={17} />
                        <span>
                            Sprawdź u organizatora: {unmatchableNeeds.map((need) => need.name).join(', ')} – dane
                            wydarzeń nie zawierają takich informacji.
                        </span>
                    </div>
                )}

                {fallbackDay && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            W wybranym terminie nie ma wydarzeń{isPlanB && ' pod dachem'}. Najbliższe:{' '}
                            <strong>{fallbackDay}</strong>.
                        </span>
                    </div>
                )}

                {!busy && !error && radius && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            W promieniu {filters.radiusKm} km od: {origin?.label}.{' '}
                            {radius.withoutCoordinates > 0 &&
                                `Pominięto ${radius.withoutCoordinates} ${pluralizeEvents(radius.withoutCoordinates)} bez współrzędnych – źródło nie podaje dokładnej lokalizacji.`}
                        </span>
                    </div>
                )}

                {!busy && !error && unknownPriceCount > 0 && budgetLimits && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            {unknownPriceCount} {pluralizeEvents(unknownPriceCount)} bez podanej ceny – nie możemy
                            potwierdzić, czy {unknownPriceCount === 1 ? 'mieści' : 'mieszczą'} się w budżecie. Możesz je
                            ukryć w Filtrach.
                        </span>
                    </div>
                )}

                {hitLimit && (
                    <div className="discover-notice" role="status">
                        <Info size={17} />
                        <span>
                            W tym czasie jest ponad {MAX_RESULTS} wydarzeń – przeszukujemy pierwsze {MAX_RESULTS}.
                            Zawęź godziny, aby objąć wszystkie.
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
                                        ? 'Brak wydarzeń zgodnych z zainteresowaniami grupy.'
                                        : 'Brak wydarzeń zgodnych z Twoimi zainteresowaniami.'
                                    : 'Brak zapisanych zainteresowań.'}
                            </strong>{' '}
                            Pokazujemy wydarzenia{isPlanB && ' pod dachem'}, które spełniają pozostałe wybrane filtry.
                        </span>
                    </div>
                )}

                {renderResults()}

                {sources.length > 0 && (
                    <p className="discover-sources">
                        <Database size={13} />
                        Dane:{' '}
                        {sources
                            .map(
                                (source) =>
                                    `${source.name ?? source.source.toUpperCase()} (${source.count} ${pluralizeEvents(source.count)}, pobrane ${new Date(
                                        source.lastFetchedAt
                                    ).toLocaleString('pl-PL', { dateStyle: 'short', timeStyle: 'short' })})`
                            )
                            .join(', ')}
                        {(USE_DEMO_DATA || offlineDemo) && (
                            <span className="discover-demo-badge">tryb demo – plik lokalny</span>
                        )}
                    </p>
                )}
            </section>

            <footer className="dashboard-footer">
                <span>GdańskSięDzieje</span>
                <span>Odkrywaj. Planuj. Korzystaj z życia.</span>
            </footer>

            {accountPrompt && !isLoggedIn && (
                <AccountPrompt
                    onLogin={onLogin}
                    onRegister={onRegister}
                    onClose={() => setAccountPrompt(null)}
                    {...(accountPrompt === 'match'
                        ? {
                              title: 'Dopasuj wydarzenia do siebie',
                              message:
                                  'Zaloguj się, żeby dopasować wydarzenia do zainteresowań z Twojego profilu, profili bliskich lub grupy.',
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
