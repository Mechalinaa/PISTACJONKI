import { useState } from 'react'
import { BookmarkPlus, CircleCheck } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { useLabels } from '../../profiles/hooks/useLabels'
import { fetchOwnProfile, updateOwnProfile } from '../../profiles/services/profilesService'
import { getCategoryLabel } from '../utils/eventUtils'
import { useTranslation } from 'react-i18next'

type SaveAsPreferencesProps = {
    categories: string[] // kategorie zaznaczone w „Odkrywaj wszystko”
    budget: number | null // wybrany budżet na osobę (null = każda cena)
    freeOnly: boolean
}

// „Zapisz jako moje preferencje” – świadome przeniesienie bieżących filtrów do profilu (PUT /api/me/profile).
// Zapisujemy tylko to, co profil obsługuje:
//  - kategorie → zainteresowania interest.<kategoria> (dopisane do istniejących, nic nie usuwamy),
//  - budżet / „tylko bezpłatne” → maksymalny budżet.
// Data, godziny i miejsce startu NIE są częścią profilu w API – zostają tylko w bieżącym wyszukiwaniu.
function SaveAsPreferences({ categories, budget, freeOnly }: SaveAsPreferencesProps) {
    const { t } = useTranslation()
    const { byCode } = useLabels()
    const [open, setOpen] = useState(false)
    const [saved, setSaved] = useState(false)

    // Tylko kategorie, które mają odpowiadające zainteresowanie w słowniku etykiet
    const interestCodes = categories.map((category) => `interest.${category}`).filter((code) => byCode.has(code))
    const newBudget = freeOnly ? 0 : budget

    if (interestCodes.length === 0 && newBudget === null) return null

    return (
        <>
            <button
                type="button"
                className="discover-outline-button save-preferences-button"
                onClick={() => {
                    setSaved(false)
                    setOpen(true)
                }}
            >
                {saved ? <CircleCheck size={16} /> : <BookmarkPlus size={16} />}
                {saved ? t('savePrefs.saved') : t('savePrefs.save')}
            </button>

            {open && (
                <ConfirmDialog
                    title={t('savePrefs.confirmTitle')}
                    confirmLabel={t('savePrefs.confirm')}
                    danger={false}
                    onClose={() => setOpen(false)}
                    onConfirm={async () => {
                        const profile = await fetchOwnProfile()
                        await updateOwnProfile({
                            displayName: profile.displayName,
                            birthYear: profile.birthYear,
                            maxBudget: newBudget ?? profile.maxBudget,
                            languages: profile.languages,
                            labels: [...new Set([...profile.labels, ...interestCodes])],
                            note: profile.note,
                            needsVisibleToGroups: profile.needsVisibleToGroups ?? false,
                        })
                        setSaved(true)
                    }}
                >
                    <p>{t('savePrefs.willAdd')}</p>
                    <ul>
                        {interestCodes.length > 0 && (
                            <li>
                                {t('savePrefs.interests')}{' '}
                                <strong>{categories.filter((c) => byCode.has(`interest.${c}`)).map(getCategoryLabel).join(', ')}</strong>
                            </li>
                        )}
                        {newBudget !== null && (
                            <li>
                                {t('savePrefs.maxBudget')} <strong>{newBudget === 0 ? t('savePrefs.freeOnly') : t('common.price', { amount: newBudget })}</strong>
                            </li>
                        )}
                    </ul>
                    <p>{t('savePrefs.rest')}</p>
                </ConfirmDialog>
            )}
        </>
    )
}

export default SaveAsPreferences
