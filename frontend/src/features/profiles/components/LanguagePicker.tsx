import { Check } from 'lucide-react'

import { PROFILE_LANGUAGES } from '../utils/profileUtils'
import { useTranslation } from 'react-i18next'

type LanguagePickerProps = {
    selected: string[] // kody ISO 639-1
    // Zmiana przez funkcję (aktualna lista → nowa) – szybkie kliknięcia nie gubią zaznaczeń
    onChange: (update: (current: string[]) => string[]) => void
}

// Wybór języków: tylko polski, angielski i ukraiński
function LanguagePicker({ selected, onChange }: LanguagePickerProps) {
    const { t } = useTranslation()
    const toggle = (code: string) => {
        onChange((current) =>
            current.includes(code) ? current.filter((item) => item !== code) : [...current, code]
        )
    }

    return (
        <div className="profile-label-options" role="group" aria-label={t('errors.fields.languages')}>
            {PROFILE_LANGUAGES.map((code) => {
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
                        {t(`languages.${code}`)}
                    </button>
                )
            })}
        </div>
    )
}

export default LanguagePicker
