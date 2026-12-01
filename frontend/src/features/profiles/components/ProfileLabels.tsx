import { Check, HeartPulse, Info, SlidersHorizontal, Sparkles } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'

import type { Label, LabelType } from '../types/profile'
import { MAX_LABELS } from '../utils/profileUtils'

type ProfileLabelsProps = {
    labels: Label[] // cały słownik z GET /api/labels
    selected: string[] // zaznaczone kody
    // Zmiana przez funkcję (aktualna lista → nowa) – szybkie kliknięcia nie gubią zaznaczeń
    onChange: (update: (current: string[]) => string[]) => void
    hasHealthConsent: boolean
}

const SECTIONS: { type: LabelType; title: string; description: string; icon: LucideIcon }[] = [
    {
        type: 'INTEREST',
        title: 'Zainteresowania',
        description: 'Co lubisz robić? Na tej podstawie dobierzemy wydarzenia.',
        icon: Sparkles,
    },
    {
        type: 'NEED',
        title: 'Potrzeby i ograniczenia',
        description: 'Warunki, które muszą być spełnione, żeby wyjście było komfortowe.',
        icon: HeartPulse,
    },
    {
        type: 'PREFERENCE',
        title: 'Preferencje',
        description: 'Miękkie wskazówki – pomagają ułożyć kolejność propozycji.',
        icon: SlidersHorizontal,
    },
]

const UNMATCHABLE_HINT =
    'Wydarzenia nie mają jeszcze takiej informacji – nie filtrujemy po niej, ale przypomnimy, by sprawdzić u organizatora.'

// Wybór wielu etykiet jako chipy, pogrupowane według `type` ze słownika.
// Pokazujemy `name`, zapisujemy `code`.
function ProfileLabels({ labels, selected, onChange, hasHealthConsent }: ProfileLabelsProps) {
    const toggle = (code: string) => {
        onChange((current) =>
            current.includes(code) ? current.filter((item) => item !== code) : [...current, code]
        )
    }

    const selectedNeeds = labels.filter((label) => label.type === 'NEED' && selected.includes(label.code))

    return (
        <div className="profile-labels">
            {SECTIONS.map(({ type, title, description, icon: Icon }) => {
                const sectionLabels = labels.filter((label) => label.type === type)
                if (sectionLabels.length === 0) return null
                const selectedCount = sectionLabels.filter((label) => selected.includes(label.code)).length

                return (
                    <fieldset key={type} className={`profile-label-section ${type.toLowerCase()}`}>
                        <legend>
                            <Icon size={16} />
                            {title}
                            {selectedCount > 0 && <span className="ui-badge green">{selectedCount}</span>}
                        </legend>
                        <p className="ui-muted">{description}</p>

                        {type === 'NEED' && (
                            <div className="ui-alert info">
                                <Info size={16} />
                                <span>
                                    To dane o zdrowiu. Zapiszemy je tylko za Twoją zgodą
                                    {hasHealthConsent ? ' (zgoda jest już wyrażona).' : ' – zapytamy o nią przy zapisie.'}
                                </span>
                            </div>
                        )}

                        <div className="profile-label-options">
                            {sectionLabels.map((label) => {
                                const isSelected = selected.includes(label.code)
                                return (
                                    <button
                                        type="button"
                                        key={label.code}
                                        className={`profile-label-option ${isSelected ? 'selected' : ''}`}
                                        aria-pressed={isSelected}
                                        onClick={() => toggle(label.code)}
                                        title={label.matchable ? undefined : UNMATCHABLE_HINT}
                                    >
                                        {isSelected && <Check size={14} />}
                                        {label.name}
                                        {!label.matchable && (
                                            <span className="profile-label-unmatchable" aria-label="Brak odpowiednika w danych wydarzeń">
                                                i
                                            </span>
                                        )}
                                    </button>
                                )
                            })}
                        </div>

                        {type === 'NEED' && selectedNeeds.some((label) => !label.matchable) && (
                            <p className="ui-field-hint">
                                Etykiety oznaczone „i”: {UNMATCHABLE_HINT.toLowerCase()}
                            </p>
                        )}
                    </fieldset>
                )
            })}

            {selected.length > MAX_LABELS && (
                <p className="ui-field-error">
                    Wybrano {selected.length} etykiet – maksymalnie można zapisać {MAX_LABELS}.
                </p>
            )}
        </div>
    )
}

export default ProfileLabels
