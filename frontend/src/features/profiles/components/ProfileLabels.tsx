import { useState } from 'react'
import { Check, ChevronDown } from 'lucide-react'

import type { Label } from '../types/profile'
import { useTranslation } from 'react-i18next'

type ProfileLabelsProps = {
    labels: Label[] // etykiety JEDNEGO typu ze słownika GET /api/labels
    selected: string[] // wszystkie zaznaczone kody w profilu
    // Zmiana przez funkcję (aktualna lista → nowa) – szybkie kliknięcia nie gubią zaznaczeń
    onChange: (update: (current: string[]) => string[]) => void
    initialVisible?: number // ile opcji pokazać od razu (reszta po „Pokaż więcej”)
}


// Wybór etykiet jako chipy. Pokazujemy `name`, zapisujemy `code`.
function ProfileLabels({ labels, selected, onChange, initialVisible }: ProfileLabelsProps) {
    const { t } = useTranslation()
    const [showAll, setShowAll] = useState(false)

    const toggle = (code: string) => {
        onChange((current) =>
            current.includes(code) ? current.filter((item) => item !== code) : [...current, code]
        )
    }

    // Zwinięta lista: pierwsze N opcji + wszystkie już zaznaczone
    const canCollapse = initialVisible !== undefined && labels.length > initialVisible
    const visible =
        canCollapse && !showAll
            ? labels.filter((label, index) => index < initialVisible || selected.includes(label.code))
            : labels
    const hiddenCount = labels.length - visible.length

    const selectedUnmatchable = labels.some((label) => !label.matchable && selected.includes(label.code))

    return (
        <>
            <div className="profile-label-options">
                {visible.map((label) => {
                    const isSelected = selected.includes(label.code)
                    return (
                        <button
                            type="button"
                            key={label.code}
                            className={`profile-label-option ${isSelected ? 'selected' : ''}`}
                            aria-pressed={isSelected}
                            onClick={() => toggle(label.code)}
                            title={label.matchable ? undefined : t('labels.unmatchableHint')}
                        >
                            {isSelected && <Check size={14} />}
                            {label.name}
                            {!label.matchable && (
                                <span className="profile-label-unmatchable" aria-label={t('labels.unmatchableAria')}>
                                    i
                                </span>
                            )}
                        </button>
                    )
                })}

                {hiddenCount > 0 && (
                    <button type="button" className="profile-label-more" onClick={() => setShowAll(true)}>
                        {t('common.showMore', { count: hiddenCount })}
                        <ChevronDown size={14} />
                    </button>
                )}
            </div>

            {selectedUnmatchable && <p className="ui-field-hint">{t('labels.unmatchableMarked', { hint: t('labels.unmatchableHint').toLowerCase() })}</p>}
        </>
    )
}

export default ProfileLabels
