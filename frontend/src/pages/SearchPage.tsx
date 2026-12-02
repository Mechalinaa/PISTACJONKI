import { useMemo, useRef, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { CircleAlert, RefreshCw, RotateCcw, Search, SearchX, SlidersHorizontal } from 'lucide-react'

import EventGrid, { EventGridSkeleton } from '../features/discover/components/EventGrid'
import EventDetails from '../features/discover/components/EventDetails'
import CategoryIcon from '../features/discover/components/CategoryIcon'
import AccountPrompt from '../features/auth/components/AccountPrompt'
import { useEvents } from '../features/discover/hooks/useEvents'
import { useSavedEvents } from '../features/discover/hooks/useSavedEvents'
import { fetchDistricts } from '../features/discover/utils/districts'
import {
    ALL_CATEGORIES,
    getCategoryLabel,
    getTodayDate,
    pluralizeEvents,
    toIsoWithOffset,
} from '../features/discover/utils/eventUtils'
import type { Event, EventQuery } from '../features/discover/types/event'
import { useApiData } from '../hooks/useApiData'
import { useAuth } from '../features/auth/useAuth'

import '../features/discover/discover.css'
import './search.css'

// „Szukaj wydarzeń” – prosty widok filtrów dla każdego (bez logowania).
// Domyślnie: cały Gdańsk, dzisiaj, bez ograniczeń. Wyniki z istniejącego GET /api/events,
// pokazane istniejącymi kartami wydarzeń (EventGrid / EventDetails).

type DateChoice = 'today' | 'tomorrow' | 'weekend' | 'week' | 'custom'
type TimeChoice = 'any' | 'morning' | 'afternoon' | 'evening'
type PriceChoice = 'any' | 'free' | '20' | '50' | '100'
type AudienceChoice = '' | 'rodziny' | 'seniorzy' | 'dzieci'

interface Criteria {
    districtId: string // '' = cały Gdańsk
    date: DateChoice
    customFrom: string
    customTo: string
    time: TimeChoice
    categories: string[]
    price: PriceChoice
    audience: AudienceChoice
}

const DEFAULTS: Criteria = {
    districtId: '',
    date: 'today',
    customFrom: getTodayDate(),
    customTo: getTodayDate(),
    time: 'any',
    categories: [],
    price: 'any',
    audience: '',
}

const DATE_OPTIONS: { value: DateChoice; label: string }[] = [
    { value: 'today', label: 'Dzisiaj' },
    { value: 'tomorrow', label: 'Jutro' },
    { value: 'weekend', label: 'Weekend' },
    { value: 'week', label: 'Najbliższe 7 dni' },
    { value: 'custom', label: 'Wybierz daty' },
]

// Godziny pory dnia (czas w Gdańsku)
const TIME_OPTIONS: { value: TimeChoice; label: string; from: string; to: string }[] = [
    { value: 'any', label: 'Dowolna', from: '00:00', to: '23:59' },
    { value: 'morning', label: 'Rano (do 12:00)', from: '06:00', to: '12:00' },
    { value: 'afternoon', label: 'Po południu (12–17)', from: '12:00', to: '17:00' },
    { value: 'evening', label: 'Wieczorem (od 17:00)', from: '17:00', to: '23:59' },
]

const PRICE_OPTIONS: { value: PriceChoice; label: string }[] = [
    { value: 'any', label: 'Bez limitu' },
    { value: 'free', label: 'Za darmo' },
    { value: '20', label: 'Do 20 zł' },
    { value: '50', label: 'Do 50 zł' },
    { value: '100', label: 'Do 100 zł' },
]

const AUDIENCE_OPTIONS: { value: AudienceChoice; label: string }[] = [
    { value: '', label: 'Wszyscy' },
    { value: 'rodziny', label: 'Rodziny' },
    { value: 'dzieci', label: 'Dzieci' },
    { value: 'seniorzy', label: 'Seniorzy' },
]

// Promień wokół środka wybranej dzielnicy
const DISTRICT_RADIUS_KM = 3

function addDays(dateKey: string, days: number): string {
    const date = new Date(`${dateKey}T12:00:00Z`)
    date.setUTCDate(date.getUTCDate() + days)
    return date.toISOString().slice(0, 10)
}

// Zakres dat (RRRR-MM-DD) dla wybranej opcji
function dateRange(criteria: Criteria): { from: string; to: string } {
    const today = getTodayDate()
    switch (criteria.date) {
        case 'tomorrow':
            return { from: addDays(today, 1), to: addDays(today, 1) }
        case 'week':
            return { from: today, to: addDays(today, 6) }
        case 'weekend': {
            const weekday = new Date(`${today}T12:00:00Z`).getUTCDay() // 0 = niedziela
            if (weekday === 0) return { from: today, to: today }
            const saturday = weekday === 6 ? today : addDays(today, 6 - weekday)
            return { from: saturday, to: addDays(saturday, 1) }
        }
        case 'custom': {
            const from = criteria.customFrom || today
            const to = criteria.customTo && criteria.customTo >= from ? criteria.customTo : from
            return { from, to }
        }
        default:
            return { from: today, to: today }
    }
}

// Godzina rozpoczęcia w Gdańsku (GG:MM) – do filtra pory dnia przy zakresie kilku dni
function warsawTime(iso: string): string {
    return new Intl.DateTimeFormat('pl-PL', {
        timeZone: 'Europe/Warsaw',
        hour: '2-digit',
        minute: '2-digit',
        hourCycle: 'h23',
    }).format(new Date(iso))
}

function readCategoryFromUrl(): string[] {
    const category = new URLSearchParams(window.location.search).get('kategoria')
    return category && (ALL_CATEGORIES as string[]).includes(category) ? [category] : []
}

// Grupa przycisków wyboru jednej opcji (radio) – duże, czytelne, z wyraźnym zaznaczeniem
function ChoiceGroup<T extends string>({
    legend,
    name,
    options,
    value,
    onChange,
    children,
}: {
    legend: string
    name: string
    options: { value: T; label: string }[]
    value: T
    onChange: (value: T) => void
    children?: ReactNode
}) {
    return (
        <fieldset className="search-group">
            <legend>{legend}</legend>
            <div className="search-chips">
                {options.map((option) => (
                    <label key={option.value} className={`search-chip ${value === option.value ? 'selected' : ''}`}>
                        <input
                            type="radio"
                            name={name}
                            value={option.value}
                            checked={value === option.value}
                            onChange={() => onChange(option.value)}
                        />
                        <span>{option.label}</span>
                    </label>
                ))}
            </div>
            {children}
        </fieldset>
    )
}

type SearchPageProps = {
    onLogin: () => void
    onRegister: () => void
}

function SearchPage({ onLogin, onRegister }: SearchPageProps) {
    const initialCategories = useMemo(() => readCategoryFromUrl(), [])
    // Wejście z kafelka kategorii: od razu pokazujemy wydarzenia z najbliższych 7 dni
    const [criteria, setCriteria] = useState<Criteria>(() =>
        initialCategories.length > 0 ? { ...DEFAULTS, categories: initialCategories, date: 'week' } : DEFAULTS
    )
    const [submitted, setSubmitted] = useState<Criteria | null>(() =>
        initialCategories.length > 0 ? { ...DEFAULTS, categories: initialCategories, date: 'week' } : null
    )
    // Widok kategorii (wejście z kafelka Odkrywaj): od razu lista, filtry schowane pod przyciskiem.
    // Chowanie panelu nie zmienia kryteriów ani wyników (wyniki zależą tylko od zatwierdzonych kryteriów).
    const categoryView = initialCategories.length > 0
    const [filtersOpen, setFiltersOpen] = useState(!categoryView)
    const [details, setDetails] = useState<Event | null>(null)
    const [accountPrompt, setAccountPrompt] = useState(false)
    const resultsRef = useRef<HTMLElement>(null)

    const { status, me } = useAuth()
    const isLoggedIn = status === 'authenticated'
    const saved = useSavedEvents(isLoggedIn && me ? me.id : null)

    const districts = useApiData('search-districts', fetchDistricts).data ?? []

    const update = <K extends keyof Criteria>(key: K, value: Criteria[K]) =>
        setCriteria((current) => ({ ...current, [key]: value }))

    const toggleCategory = (category: string) =>
        update(
            'categories',
            criteria.categories.includes(category)
                ? criteria.categories.filter((item) => item !== category)
                : [...criteria.categories, category]
        )

    const handleSubmit = (event: FormEvent) => {
        event.preventDefault()
        setSubmitted({ ...criteria })
        // Po wyszukaniu przenosimy wzrok (i fokus czytnika) do wyników
        window.setTimeout(() => resultsRef.current?.focus(), 50)
    }

    const isSaved = (id: string) => isLoggedIn && saved.isSaved(id)
    const toggleSaved = (id: string) => {
        if (isLoggedIn) saved.toggleSaved(id)
        else setAccountPrompt(true)
    }

    return (
        <div className="dashboard search-page">
            <h1 className="search-title">
                {categoryView ? initialCategories.map(getCategoryLabel).join(', ') : 'Szukaj wydarzeń'}
            </h1>

            {categoryView && (
                <button
                    type="button"
                    className={`search-filters-toggle ${filtersOpen ? 'open' : ''}`}
                    onClick={() => setFiltersOpen((open) => !open)}
                    aria-expanded={filtersOpen}
                    aria-controls="search-filters"
                >
                    <SlidersHorizontal size={22} aria-hidden="true" />
                    {filtersOpen ? 'Ukryj filtry' : 'Pokaż filtry'}
                </button>
            )}

            <form
                id="search-filters"
                className="search-form"
                onSubmit={handleSubmit}
                aria-label="Filtry wyszukiwania"
                hidden={!filtersOpen}
            >
                <div className="search-group">
                    <label htmlFor="search-district" className="search-legend">
                        Gdzie?
                    </label>
                    <select
                        id="search-district"
                        className="search-select"
                        value={criteria.districtId}
                        onChange={(event) => update('districtId', event.target.value)}
                    >
                        <option value="">Cały Gdańsk</option>
                        {districts.map((district) => (
                            <option key={district.id} value={district.id}>
                                {district.name}
                            </option>
                        ))}
                    </select>
                </div>

                <ChoiceGroup legend="Kiedy?" name="date" options={DATE_OPTIONS} value={criteria.date} onChange={(v) => update('date', v)}>
                    {criteria.date === 'custom' && (
                        <div className="search-dates">
                            <label>
                                Od
                                <input
                                    type="date"
                                    value={criteria.customFrom}
                                    min={getTodayDate()}
                                    onChange={(event) => update('customFrom', event.target.value)}
                                />
                            </label>
                            <label>
                                Do
                                <input
                                    type="date"
                                    value={criteria.customTo}
                                    min={criteria.customFrom || getTodayDate()}
                                    onChange={(event) => update('customTo', event.target.value)}
                                />
                            </label>
                        </div>
                    )}
                </ChoiceGroup>

                <ChoiceGroup legend="O której?" name="time" options={TIME_OPTIONS} value={criteria.time} onChange={(v) => update('time', v)} />

                <fieldset className="search-group">
                    <legend>Co Cię interesuje?</legend>
                    <div className="search-categories">
                        {ALL_CATEGORIES.map((category) => {
                            const selected = criteria.categories.includes(category)
                            return (
                                <button
                                    key={category}
                                    type="button"
                                    className={`search-category ${selected ? 'selected' : ''}`}
                                    aria-pressed={selected}
                                    onClick={() => toggleCategory(category)}
                                >
                                    <CategoryIcon category={category} size={26} />
                                    <span>{getCategoryLabel(category)}</span>
                                </button>
                            )
                        })}
                    </div>
                </fieldset>

                <ChoiceGroup legend="Ile chcesz wydać?" name="price" options={PRICE_OPTIONS} value={criteria.price} onChange={(v) => update('price', v)} />

                <ChoiceGroup legend="Dla kogo?" name="audience" options={AUDIENCE_OPTIONS} value={criteria.audience} onChange={(v) => update('audience', v)} />

                <div className="search-actions">
                    <button type="submit" className="search-submit">
                        <Search size={20} aria-hidden="true" />
                        Pokaż wydarzenia
                    </button>
                    <button type="button" className="search-reset" onClick={() => setCriteria(DEFAULTS)}>
                        <RotateCcw size={17} aria-hidden="true" />
                        Wyczyść
                    </button>
                </div>
            </form>

            {submitted && (
                <section className="search-results" ref={resultsRef} tabIndex={-1} aria-labelledby="search-results-title">
                    <SearchResults
                        criteria={submitted}
                        districts={districts}
                        isSaved={isSaved}
                        onToggleSave={toggleSaved}
                        onOpenDetails={setDetails}
                    />
                </section>
            )}

            {details && (
                <EventDetails
                    event={details}
                    match={null}
                    isGroup={false}
                    isSaved={isSaved(details.id)}
                    onToggleSave={toggleSaved}
                    onClose={() => setDetails(null)}
                />
            )}

            {accountPrompt && !isLoggedIn && (
                <AccountPrompt onLogin={onLogin} onRegister={onRegister} onClose={() => setAccountPrompt(false)} />
            )}
        </div>
    )
}

type SearchResultsProps = {
    criteria: Criteria
    districts: { id: string; lat: number; lng: number; name: string }[]
    isSaved: (id: string) => boolean
    onToggleSave: (id: string) => void
    onOpenDetails: (event: Event) => void
}

// Wyniki dla zatwierdzonych kryteriów (osobny komponent – zapytanie startuje dopiero po „Pokaż wydarzenia”)
function SearchResults({ criteria, districts, isSaved, onToggleSave, onOpenDetails }: SearchResultsProps) {
    const { from, to } = dateRange(criteria)
    const slot = TIME_OPTIONS.find((option) => option.value === criteria.time) ?? TIME_OPTIONS[0]
    const singleDay = from === to
    const district = districts.find((item) => item.id === criteria.districtId) ?? null

    const query: EventQuery = {
        // Jeden dzień: pora dnia od razu w zapytaniu; kilka dni: cały zakres, porę filtrujemy niżej
        from: toIsoWithOffset(from, singleDay ? slot.from : '00:00'),
        to: toIsoWithOffset(to, singleDay ? slot.to : '23:59'),
        limit: 500,
    }
    if (criteria.categories.length > 0) query.category = criteria.categories
    if (criteria.price === 'free') query.free = true
    else if (criteria.price !== 'any') query.maxPrice = Number(criteria.price)
    if (criteria.audience) query.audience = criteria.audience
    if (district) {
        query.lat = district.lat
        query.lng = district.lng
        query.radiusKm = DISTRICT_RADIUS_KM
    }

    const { events, loading, error, retry } = useEvents(query)

    const visible =
        singleDay || criteria.time === 'any'
            ? events
            : events.filter((event) => {
                  if (!event.timeKnown) return true // godzina nieznana – nie wykluczamy
                  const start = warsawTime(event.start)
                  return start >= slot.from && start < slot.to
              })

    if (loading) {
        return (
            <>
                <h2 id="search-results-title" className="search-results-title" aria-live="polite">
                    Szukam wydarzeń…
                </h2>
                <EventGridSkeleton />
            </>
        )
    }

    if (error) {
        return (
            <div className="search-empty" role="alert">
                <CircleAlert size={28} aria-hidden="true" />
                <h2 id="search-results-title">Nie udało się pobrać wydarzeń</h2>
                <p>Sprawdź połączenie z internetem i spróbuj ponownie.</p>
                <button type="button" className="search-reset" onClick={retry}>
                    <RefreshCw size={17} aria-hidden="true" />
                    Spróbuj ponownie
                </button>
            </div>
        )
    }

    if (visible.length === 0) {
        return (
            <div className="search-empty" role="status">
                <SearchX size={28} aria-hidden="true" />
                <h2 id="search-results-title">Nie znaleźliśmy wydarzeń</h2>
                <p>Spróbuj wybrać inny dzień, większy budżet albo mniej kategorii.</p>
            </div>
        )
    }

    return (
        <>
            <h2 id="search-results-title" className="search-results-title" aria-live="polite">
                Znaleźliśmy {visible.length} {pluralizeEvents(visible.length)}
            </h2>
            <EventGrid
                events={visible}
                matches={null}
                isGroup={false}
                isSaved={isSaved}
                onToggleSave={onToggleSave}
                onOpenDetails={onOpenDetails}
            />
        </>
    )
}

export default SearchPage
