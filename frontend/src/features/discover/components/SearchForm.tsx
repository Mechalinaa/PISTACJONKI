import { useState } from 'react'
import type { FormEvent } from 'react'
import {
    CalendarDays,
    ChevronRight,
    CircleAlert,
    Clock3,
    Compass,
    MapPin,
    Sparkles,
    Wallet,
} from 'lucide-react'

import type { SearchFormValues, SearchProfileOption } from '../types/event'
import { useRecommendationProfile } from '../hooks/useSearchProfiles'
import { SELF_OPTION_ID } from '../utils/profileMapping'
import ProfileSelector from './ProfileSelector'
import InterestPreview from './InterestPreview'

type SearchFormProps = {
    options: SearchProfileOption[] // mój profil, podopieczni i grupy z prawdziwego konta
    optionsLoading: boolean
    isGuest: boolean
    initialValues: SearchFormValues
    onSearch: (values: SearchFormValues) => void
    // Budżet działa od razu (filtr w przeglądarce), bez ponownego wyszukiwania.
    // budgetMax = najwyższa znana cena wydarzeń spełniających pozostałe kryteria; null = brak znanych cen
    budget: number
    budgetMax: number | null
    budgetBaseCount: number // ile wydarzeń spełnia pozostałe kryteria (podstawa zakresu)
    budgetNote: string | null // np. limit z profilu
    onBudgetChange: (budget: number) => void
    locationSuggestions: string[] // nazwy dzielnic z GET /api/districts
    locationError: string // wpisanego miejsca nie ma w słowniku dzielnic
    onEditProfile: () => void
    onLogin: () => void
    submitLabel?: string // np. „Wygeneruj Plan B” w zakładce Plan B
}

// Karta „Zaplanuj swój dzień”.
// Formularz trzyma wpisywane wartości u siebie i przekazuje je dalej dopiero po kliknięciu przycisku.
function SearchForm({
    options,
    optionsLoading,
    isGuest,
    initialValues,
    onSearch,
    budget,
    budgetMax,
    budgetBaseCount,
    budgetNote,
    onBudgetChange,
    locationSuggestions,
    locationError,
    onEditProfile,
    onLogin,
    submitLabel = 'Znajdź pomysł na dziś',
}: SearchFormProps) {
    const [values, setValues] = useState<SearchFormValues>(initialValues)
    const [error, setError] = useState('')

    // Zmienia jedno pole formularza
    const updateField = <K extends keyof SearchFormValues>(field: K, value: SearchFormValues[K]) => {
        setValues((current) => ({ ...current, [field]: value }))
        setError('')
    }

    // Podgląd zainteresowań wybranej (jeszcze niezatwierdzonej) osoby lub grupy – z prawdziwego konta
    const selectedOptionId = isGuest ? null : values.profileId || SELF_OPTION_ID
    const selected = useRecommendationProfile(selectedOptionId)

    const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()

        if (!values.date) {
            setError('Wybierz dzień.')
            return
        }

        // Godziny w formacie GG:MM można porównać jak tekst
        if (values.endTime <= values.startTime) {
            setError('Godzina „Do której?” musi być późniejsza niż „Od której?”.')
            return
        }

        onSearch(values)
    }

    return (
        <section className="planning-card">
            <div className="card-heading">
                <div className="heading-icon">
                    <Compass size={21} />
                </div>

                <div>
                    <h2>Zaplanuj swój dzień</h2>
                    <p>Powiedz nam, ile masz czasu i budżetu. Resztą zajmiemy się my.</p>
                </div>
            </div>

            <form onSubmit={handleSubmit} noValidate>
                <div className="discover-form-grid">
                    <div className="discover-span-3">
                        <ProfileSelector
                            options={options}
                            value={selectedOptionId ?? ''}
                            onChange={(profileId) => updateField('profileId', profileId)}
                            isGuest={isGuest}
                            loading={optionsLoading}
                            onLogin={onLogin}
                        />
                    </div>

                    <div className="form-field discover-span-3">
                        <label htmlFor="location">
                            <MapPin size={16} />
                            Skąd wyruszasz?
                        </label>
                        <input
                            id="location"
                            type="text"
                            placeholder="Np. Wrzeszcz albo Oliwa"
                            list="discover-districts"
                            value={values.startLocation}
                            onChange={(e) => updateField('startLocation', e.target.value)}
                            aria-invalid={locationError !== ''}
                            aria-describedby="location-note"
                        />
                        <datalist id="discover-districts">
                            {locationSuggestions.map((name) => (
                                <option key={name} value={name} />
                            ))}
                        </datalist>
                        <small id="location-note" className={`discover-field-note ${locationError ? 'error' : ''}`}>
                            {locationError || 'Dzielnica Gdańska – od niej policzymy odległość do wydarzeń.'}
                        </small>
                    </div>

                    <div className="form-field discover-span-2">
                        <label htmlFor="date">
                            <CalendarDays size={16} />
                            Kiedy?
                        </label>
                        <input
                            id="date"
                            type="date"
                            value={values.date}
                            onChange={(e) => updateField('date', e.target.value)}
                        />
                    </div>

                    <div className="form-field discover-span-2">
                        <label htmlFor="start-time">
                            <Clock3 size={16} />
                            Od której masz czas?
                        </label>
                        <input
                            id="start-time"
                            type="time"
                            value={values.startTime}
                            onChange={(e) => updateField('startTime', e.target.value)}
                        />
                    </div>

                    <div className="form-field discover-span-2">
                        <label htmlFor="end-time">
                            <Clock3 size={16} />
                            Do której?
                        </label>
                        <input
                            id="end-time"
                            type="time"
                            value={values.endTime}
                            onChange={(e) => updateField('endTime', e.target.value)}
                            aria-invalid={values.endTime <= values.startTime}
                        />
                    </div>
                </div>

                <div className="form-divider" />

                <div className="budget-section">
                    <div className="budget-heading">
                        <label htmlFor="budget">
                            <Wallet size={17} />
                            Jaki masz budżet?
                        </label>
                        <strong className="budget-value">
                            {budgetMax === null
                                ? 'bez limitu'
                                : budgetMax === 0
                                  ? 'tylko bezpłatne'
                                  : budget >= budgetMax
                                  ? `do ${budgetMax} zł · każda cena`
                                  : `do ${budget} zł`}
                        </strong>
                    </div>

                    {/* Zakres 0 – najwyższa znana cena wydarzeń spełniających pozostałe kryteria */}
                    <input
                        id="budget"
                        className="budget-slider"
                        type="range"
                        min="0"
                        max={budgetMax ?? 0}
                        step="1"
                        value={budgetMax === null ? 0 : Math.min(budget, budgetMax)}
                        disabled={budgetMax === null || budgetMax === 0}
                        onChange={(e) => onBudgetChange(Number(e.target.value))}
                        aria-describedby="budget-note"
                    />

                    <div className="slider-labels">
                        <span>0 zł</span>
                        <span>{budgetMax ?? 0} zł</span>
                    </div>

                    <small id="budget-note" className="discover-field-note">
                        {budgetBaseCount === 0
                            ? 'Brak wydarzeń spełniających pozostałe kryteria – zakres ustalimy, gdy jakieś się pojawią.'
                            : budgetMax === null
                            ? 'Żadne pasujące wydarzenie nie ma znanej ceny – budżet niczego nie ogranicza.'
                            : budgetMax === 0
                              ? 'Wszystkie pasujące wydarzenia ze znaną ceną są bezpłatne.'
                              : `Cena biletu na osobę. Najdroższe pasujące wydarzenie: ${budgetMax} zł.`}
                        {budgetNote && ` ${budgetNote}`}
                    </small>
                </div>

                <div className="form-divider" />

                <InterestPreview
                    profile={selected.profile}
                    type={selected.type}
                    loading={selected.loading}
                    failed={selected.error !== null}
                    isGuest={isGuest}
                    onEditProfile={onEditProfile}
                />

                <div className="form-divider" />

                <div className="form-bottom">
                    <div className="form-note">
                        <Sparkles size={17} />
                        <span>Szukamy wydarzeń, które trwają w wybranym czasie.</span>
                    </div>

                    <button className="submit-button" type="submit">
                        {submitLabel}
                        <ChevronRight size={18} />
                    </button>
                </div>

                {error && (
                    <div className="discover-form-error" role="alert">
                        <CircleAlert size={18} />
                        {error}
                    </div>
                )}
            </form>
        </section>
    )
}

export default SearchForm
