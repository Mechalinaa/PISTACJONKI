import { useState } from 'react'
import { CircleCheck, Eraser, Save } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { describeApiError } from '../../../services/apiErrors'
import { toApiError } from '../../../services/apiClient'
import { useAuth } from '../../auth/useAuth'
import { giveHealthDataConsent } from '../../auth/accountService'
import { useLabels } from '../hooks/useLabels'
import { fetchOwnProfile, updateOwnProfile } from '../services/profilesService'
import type { Label, LabelType, Profile } from '../types/profile'
import HealthConsent from './HealthConsent'
import LanguagePicker from './LanguagePicker'
import ProfileLabels from './ProfileLabels'
import { useTranslation } from 'react-i18next'
import { i18n } from '../../../i18n'

// Preferencje = profil własny z backendu (GET/PUT /api/me/profile). Edycja w miejscu, bez okna:
// 1. Zainteresowania (etykiety INTEREST), 2. Filtry (budżet, języki, preferencje, dostępność).
// PUT to pełna zamiana – pola spoza formularza (imię, rok urodzenia, notatka) odsyłamy bez zmian.

// Etykiety w języku interfejsu: budgetLabel()
const BUDGETS: { value: number | null }[] = [
    { value: null },
    { value: 0 },
    { value: 20 },
    { value: 50 },
    { value: 100 },
]

interface Values {
    labels: string[]
    languages: string[]
    maxBudget: number | null
}

const toValues = (profile: Profile): Values => ({
    labels: profile.labels,
    languages: profile.languages,
    maxBudget: profile.maxBudget,
})

// null = bez limitu, 0 = za darmo, liczba = „Do X zł”
function budgetLabel(value: number | null): string {
    if (value === null) return i18n.t('preferences.budgets.none')
    if (value === 0) return i18n.t('preferences.budgets.free')
    return i18n.t('preferences.budgets.upTo', { amount: value })
}

function sameValues(a: Values, b: Values): boolean {
    const sameList = (x: string[], y: string[]) => x.length === y.length && x.every((item) => y.includes(item))
    return sameList(a.labels, b.labels) && sameList(a.languages, b.languages) && a.maxBudget === b.maxBudget
}

function PreferencesEditor() {
    const { t } = useTranslation()
    const { me, refreshMe } = useAuth()
    const own = useApiData(me ? `own-profile:${me.id}` : null, fetchOwnProfile)
    if (own.loading && !own.data) return <LoadingBox text={t('preferences.loading')} />
    if (own.error) return <ErrorBox error={own.error} onRetry={own.reload} />
    if (!own.data) return null
    // Formularz trzyma własny stan; po zapisie porównuje go z odświeżonym profilem z serwera
    return (
        <Editor
            profile={own.data}
            onSaved={() => {
                own.reload()
                void refreshMe().catch(() => {})
            }}
        />
    )
}

const WHEELCHAIR = 'need.wheelchair'

function Editor({ profile, onSaved }: { profile: Profile; onSaved: () => void }) {
    const { t } = useTranslation()
    const { me, refreshMe } = useAuth()
    const labelsState = useLabels()
    const [values, setValues] = useState<Values>(() => toValues(profile))
    const [busy, setBusy] = useState(false)
    const [message, setMessage] = useState<{ type: 'success' | 'error'; text: string } | null>(null)
    const [consentRequired, setConsentRequired] = useState(false)
    const [confirmClear, setConfirmClear] = useState(false)

    const changed = !sameValues(values, toValues(profile))
    const ofType = (type: LabelType): Label[] => labelsState.labels.filter((label) => label.type === type)
    const isNeed = (code: string) => labelsState.byCode.get(code)?.type === 'NEED'

    const updateList = (field: 'labels' | 'languages') => (change: (current: string[]) => string[]) => {
        setMessage(null)
        setValues((current) => ({ ...current, [field]: change(current[field]) }))
    }

    const save = async (next: Values) => {
        setBusy(true)
        setMessage(null)
        try {
            await updateOwnProfile({
                displayName: profile.displayName,
                birthYear: profile.birthYear,
                note: profile.note,
                needsVisibleToGroups: profile.needsVisibleToGroups ?? false,
                maxBudget: next.maxBudget,
                languages: next.languages,
                labels: next.labels,
            })
            setMessage({ type: 'success', text: t('common.saved') })
            onSaved()
        } catch (err) {
            const error = toApiError(err)
            if (error.code === 'HEALTH_DATA_CONSENT_REQUIRED') setConsentRequired(true)
            else setMessage({ type: 'error', text: describeApiError(error) })
        } finally {
            setBusy(false)
        }
    }

    const budgetIsCustom = values.maxBudget !== null && !BUDGETS.some((option) => option.value === values.maxBudget)

    if (labelsState.loading) return <LoadingBox text={t('preferences.loadingLabels')} />
    if (labelsState.error) return <ErrorBox error={labelsState.error} onRetry={labelsState.reload} />

    return (
        <form
            className="prefs-form"
            onSubmit={(event) => {
                event.preventDefault()
                void save(values)
            }}
        >
            <section className="prefs-section" aria-labelledby="prefs-interests">
                <h2 id="prefs-interests">{t('interests.title')}</h2>
                <ProfileLabels labels={ofType('INTEREST')} selected={values.labels} onChange={updateList('labels')} />
            </section>

            <section className="prefs-section" aria-labelledby="prefs-filters">
                <h2 id="prefs-filters">{t('preferences.filters')}</h2>

                <fieldset className="prefs-group">
                    <legend>{t('preferences.budget')}</legend>
                    <div className="search-chips">
                        {BUDGETS.map((option) => (
                            <label
                                key={String(option.value)}
                                className={`search-chip ${values.maxBudget === option.value ? 'selected' : ''}`}
                            >
                                <input
                                    type="radio"
                                    name="prefs-budget"
                                    checked={values.maxBudget === option.value}
                                    onChange={() => {
                                        setMessage(null)
                                        setValues((current) => ({ ...current, maxBudget: option.value }))
                                    }}
                                />
                                <span>{budgetLabel(option.value)}</span>
                            </label>
                        ))}
                        {budgetIsCustom && (
                            <span className="search-chip selected">
                                <span>{budgetLabel(values.maxBudget)}</span>
                            </span>
                        )}
                    </div>
                </fieldset>

                <fieldset className="prefs-group">
                    <legend>{t('errors.fields.languages')}</legend>
                    <LanguagePicker selected={values.languages} onChange={updateList('languages')} />
                </fieldset>

                {ofType('PREFERENCE').length > 0 && (
                    <fieldset className="prefs-group">
                        <legend>{t('preferences.likes')}</legend>
                        <ProfileLabels
                            labels={ofType('PREFERENCE')}
                            selected={values.labels}
                            onChange={updateList('labels')}
                        />
                    </fieldset>
                )}

                {/* Z potrzeb zostawiamy tylko wózek – ma odpowiednik w danych wydarzeń (accessibility.wheelchair).
                    Inne zapisane wcześniej potrzeby zostają na koncie bez zmian. */}
                {ofType('NEED').some((label) => label.code === WHEELCHAIR) && (
                    <fieldset className="prefs-group">
                        <legend>{t('nav.accessibility')}</legend>
                        <ProfileLabels
                            labels={ofType('NEED').filter((label) => label.code === WHEELCHAIR)}
                            selected={values.labels}
                            onChange={updateList('labels')}
                        />
                    </fieldset>
                )}

            </section>

            {consentRequired && (
                <HealthConsent
                    busy={busy}
                    confirmLabel={t('preferences.consentAndSave')}
                    onConsent={async () => {
                        await giveHealthDataConsent()
                        setConsentRequired(false)
                        void refreshMe().catch(() => {})
                        await save(values)
                    }}
                    declineLabel={t('preferences.saveWithoutNeeds')}
                    onDecline={() => {
                        const withoutNeeds = { ...values, labels: values.labels.filter((code) => !isNeed(code)) }
                        setValues(withoutNeeds)
                        setConsentRequired(false)
                        void save(withoutNeeds)
                    }}
                />
            )}

            {message && (
                <p className={`prefs-message ${message.type}`} role={message.type === 'error' ? 'alert' : 'status'}>
                    {message.type === 'success' && <CircleCheck size={18} aria-hidden="true" />}
                    {message.text}
                </p>
            )}

            <div className="prefs-actions">
                <button type="submit" className="prefs-save" disabled={busy || !changed}>
                    <Save size={20} aria-hidden="true" />
                    {busy ? t('common.saving') : t('common.saveChanges')}
                </button>
                <button type="button" className="prefs-clear" onClick={() => setConfirmClear(true)} disabled={busy}>
                    <Eraser size={19} aria-hidden="true" />
                    {t('preferences.clear')}
                </button>
            </div>

            {confirmClear && me && (
                <ConfirmDialog
                    title={t('preferences.clearTitle')}
                    confirmLabel={t('preferences.clearConfirm')}
                    onClose={() => setConfirmClear(false)}
                    onConfirm={async () => {
                        const empty: Values = { labels: [], languages: [], maxBudget: null }
                        setValues(empty)
                        await save(empty)
                    }}
                >
                    <p>{t('preferences.clearText')}</p>
                </ConfirmDialog>
            )}
        </form>
    )
}

export default PreferencesEditor
