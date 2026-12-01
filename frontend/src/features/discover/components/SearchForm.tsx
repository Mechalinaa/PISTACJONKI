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

import type { SearchFormValues, SearchProfile } from '../types/event'
import ProfileSelector from './ProfileSelector'
import InterestPreview from './InterestPreview'

type SearchFormProps = {
    profiles: SearchProfile[]
    initialValues: SearchFormValues
    onSearch: (values: SearchFormValues) => void
    onEditProfile: () => void
}

// Karta „Zaplanuj swój dzień”.
// Formularz trzyma wpisywane wartości u siebie i przekazuje je dalej dopiero po kliknięciu przycisku.
function SearchForm({ profiles, initialValues, onSearch, onEditProfile }: SearchFormProps) {
    const [values, setValues] = useState<SearchFormValues>(initialValues)
    const [error, setError] = useState('')

    // Zmienia jedno pole formularza
    const updateField = <K extends keyof SearchFormValues>(field: K, value: SearchFormValues[K]) => {
        setValues((current) => ({ ...current, [field]: value }))
        setError('')
    }

    const selectedProfile =
        profiles.find((profile) => profile.id === values.profileId) ?? profiles[0]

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
                            profiles={profiles}
                            value={values.profileId}
                            onChange={(profileId) => updateField('profileId', profileId)}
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
                            placeholder="Np. Zaspa, Gdańsk"
                            value={values.startLocation}
                            onChange={(e) => updateField('startLocation', e.target.value)}
                        />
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
                        <strong className="budget-value">{values.budget} zł</strong>
                    </div>

                    <input
                        id="budget"
                        className="budget-slider"
                        type="range"
                        min="0"
                        max="300"
                        step="10"
                        value={values.budget}
                        onChange={(e) => updateField('budget', Number(e.target.value))}
                    />

                    <div className="slider-labels">
                        <span>0 zł</span>
                        <span>300 zł</span>
                    </div>
                </div>

                <div className="form-divider" />

                <InterestPreview profile={selectedProfile} onEditProfile={onEditProfile} />

                <div className="form-divider" />

                <div className="form-bottom">
                    <div className="form-note">
                        <Sparkles size={17} />
                        <span>Szukamy wydarzeń, które trwają w wybranym czasie.</span>
                    </div>

                    <button className="submit-button" type="submit">
                        Znajdź pomysł na dziś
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
