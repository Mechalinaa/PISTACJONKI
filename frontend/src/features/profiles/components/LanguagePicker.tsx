import { useState } from 'react'
import { Check, Plus, X } from 'lucide-react'

import { COMMON_LANGUAGES, MAX_LANGUAGES, getLanguageName } from '../utils/profileUtils'

type LanguagePickerProps = {
    selected: string[] // kody ISO 639-1, małe litery
    // Zmiana przez funkcję (aktualna lista → nowa) – szybkie kliknięcia nie gubią zaznaczeń
    onChange: (update: (current: string[]) => string[]) => void
}

// Wybór języków: najczęstsze jako chipy + możliwość dopisania innego kodu ISO 639-1
function LanguagePicker({ selected, onChange }: LanguagePickerProps) {
    const [customCode, setCustomCode] = useState('')
    const [error, setError] = useState('')

    const toggle = (code: string) => {
        setError('')
        if (selected.includes(code)) {
            onChange((current) => current.filter((item) => item !== code))
        } else if (selected.length >= MAX_LANGUAGES) {
            setError(`Można wybrać maksymalnie ${MAX_LANGUAGES} języków.`)
        } else {
            onChange((current) => (current.includes(code) ? current : [...current, code]))
        }
    }

    const addCustom = () => {
        const code = customCode.trim().toLowerCase()
        if (!/^[a-z]{2}$/.test(code)) {
            setError('Wpisz dwuliterowy kod języka ISO 639-1, np. „de”.')
            return
        }
        if (!selected.includes(code)) toggle(code)
        setCustomCode('')
    }

    // Języki spoza listy (np. dopisane wcześniej) też pokazujemy
    const extraCodes = selected.filter((code) => !(code in COMMON_LANGUAGES))

    return (
        <div className="language-picker">
            <div className="profile-label-options">
                {Object.keys(COMMON_LANGUAGES).map((code) => {
                    const isSelected = selected.includes(code)
                    return (
                        <button
                            type="button"
                            key={code}
                            className={`profile-label-option ${isSelected ? 'selected' : ''}`}
                            aria-pressed={isSelected}
                            onClick={() => toggle(code)}
                        >
                            {isSelected && <Check size={14} />}
                            {getLanguageName(code)}
                        </button>
                    )
                })}

                {extraCodes.map((code) => (
                    <button
                        type="button"
                        key={code}
                        className="profile-label-option selected"
                        onClick={() => toggle(code)}
                        aria-label={`Usuń język ${code}`}
                    >
                        {code.toUpperCase()}
                        <X size={13} />
                    </button>
                ))}
            </div>

            <div className="language-custom">
                <input
                    type="text"
                    value={customCode}
                    maxLength={2}
                    placeholder="Inny kod, np. nl"
                    aria-label="Kod innego języka (ISO 639-1)"
                    onChange={(e) => setCustomCode(e.target.value)}
                    onKeyDown={(e) => {
                        if (e.key === 'Enter') {
                            e.preventDefault()
                            addCustom()
                        }
                    }}
                />
                <button type="button" className="ui-button-outline" onClick={addCustom}>
                    <Plus size={14} />
                    Dodaj
                </button>
            </div>

            {error && <span className="ui-field-error">{error}</span>}
        </div>
    )
}

export default LanguagePicker
