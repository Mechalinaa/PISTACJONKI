import { useCallback, useState } from 'react'
import type { FormEvent } from 'react'
import { CalendarDays, CircleAlert, Languages, NotebookPen, RefreshCw, Tags, UserRound, Users, Wallet } from 'lucide-react'

import Modal from '../../../components/Modal'
import { useApiData } from '../../../hooks/useApiData'
import { ApiError, VALIDATION_ERROR, toApiError } from '../../../services/apiClient'
import { describeApiError, describeFieldErrors } from '../../../services/apiErrors'
import { useLabels } from '../hooks/useLabels'
import {
    createDependent,
    fetchDependent,
    fetchOwnProfile,
    giveHealthDataConsent,
    updateDependent,
    updateOwnProfile,
} from '../services/profilesService'
import type { Profile, ProfileTarget, Relation } from '../types/profile'
import {
    MAX_LABELS,
    MAX_NAME_LENGTH,
    MAX_NOTE_LENGTH,
    MIN_BIRTH_YEAR,
    RELATION_LABELS,
} from '../utils/profileUtils'
import HealthConsent from './HealthConsent'
import LanguagePicker from './LanguagePicker'
import ProfileLabels from './ProfileLabels'

type ProfileFormProps = {
    target: ProfileTarget
    hasHealthConsent: boolean
    onSaved: (profile: Profile) => void
    onConsentGiven: () => void // np. odświeżenie danych konta
    onClose: () => void
}

// Formularz edycji profilu w oknie dialogowym.
// Najpierw pobiera aktualny profil (GET /api/me/profile albo /api/me/dependents/{id}).
function ProfileForm({ target, hasHealthConsent, onSaved, onConsentGiven, onClose }: ProfileFormProps) {
    const dependentId = target.type === 'dependent' ? target.id : null

    const loadProfile = useCallback(
        () => (dependentId ? fetchDependent(dependentId) : fetchOwnProfile()),
        [dependentId]
    )
    const key = target.type === 'newDependent' ? null : `profile:${dependentId ?? 'self'}`
    const { data: profile, error, loading, reload } = useApiData(key, loadProfile)

    const title =
        target.type === 'self'
            ? 'Edytuj swój profil'
            : target.type === 'newDependent'
              ? 'Nowy profil podopiecznego'
              : 'Edytuj profil podopiecznego'

    let content
    if (target.type !== 'newDependent' && loading) {
        content = (
            <div className="ui-loading">
                <span className="ui-spinner" />
                Wczytuję profil…
            </div>
        )
    } else if (target.type !== 'newDependent' && (error || !profile)) {
        content = (
            <div className="ui-alert error" role="alert">
                <CircleAlert size={17} />
                <div>
                    {describeApiError(error)}
                    <br />
                    <button type="button" className="text-button" onClick={reload}>
                        <RefreshCw size={13} /> Spróbuj ponownie
                    </button>
                </div>
            </div>
        )
    } else {
        content = (
            <ProfileEditor
                key={profile?.id ?? 'new'}
                isSelf={target.type === 'self'}
                profile={profile}
                hasHealthConsent={hasHealthConsent}
                onSaved={onSaved}
                onConsentGiven={onConsentGiven}
                onClose={onClose}
            />
        )
    }

    return (
        <Modal title={title} onClose={onClose} size="large">
            {content}
        </Modal>
    )
}

// ------------------------------------------------------------

type ProfileEditorProps = {
    isSelf: boolean
    profile: Profile | null // null = nowy podopieczny
    hasHealthConsent: boolean
    onSaved: (profile: Profile) => void
    onConsentGiven: () => void
    onClose: () => void
}

// Wartości formularza trzymamy jako tekst – zamieniamy je na liczby/null dopiero przy zapisie
interface FormValues {
    displayName: string
    relation: Relation | ''
    birthYear: string
    maxBudget: string
    languages: string[]
    labels: string[]
    note: string
    needsVisibleToGroups: boolean
}

type FormErrors = Partial<Record<keyof FormValues, string>>

function toFormValues(profile: Profile | null): FormValues {
    return {
        displayName: profile?.displayName ?? '',
        relation: profile?.relation ?? '',
        birthYear: profile?.birthYear?.toString() ?? '',
        maxBudget: profile?.maxBudget?.toString() ?? '',
        languages: profile?.languages ?? [],
        labels: profile?.labels ?? [],
        note: profile?.note ?? '',
        needsVisibleToGroups: profile?.needsVisibleToGroups ?? false,
    }
}

function validate(values: FormValues, isSelf: boolean): FormErrors {
    const errors: FormErrors = {}
    const currentYear = new Date().getFullYear()

    const name = values.displayName.trim()
    if (!name) errors.displayName = 'Podaj nazwę profilu.'
    else if (name.length > MAX_NAME_LENGTH) errors.displayName = `Maksymalnie ${MAX_NAME_LENGTH} znaków.`

    if (!isSelf && !values.relation) errors.relation = 'Wybierz, kim jest ta osoba.'

    if (values.birthYear.trim()) {
        const year = Number(values.birthYear)
        if (!/^\d{4}$/.test(values.birthYear.trim()) || year < MIN_BIRTH_YEAR || year > currentYear) {
            errors.birthYear = `Podaj rok od ${MIN_BIRTH_YEAR} do ${currentYear}.`
        }
    }

    if (values.maxBudget.trim()) {
        const budget = values.maxBudget.trim().replace(',', '.')
        if (!/^\d{1,8}(\.\d{1,2})?$/.test(budget)) {
            errors.maxBudget = 'Podaj kwotę w złotych, np. 30 lub 12,50 (0 = tylko bezpłatne).'
        }
    }

    if (values.labels.length > MAX_LABELS) errors.labels = `Maksymalnie ${MAX_LABELS} etykiet.`
    if (values.note.length > MAX_NOTE_LENGTH) errors.note = `Maksymalnie ${MAX_NOTE_LENGTH} znaków.`

    return errors
}

function ProfileEditor({ isSelf, profile, hasHealthConsent, onSaved, onConsentGiven, onClose }: ProfileEditorProps) {
    const { labels: dictionary, byCode, error: labelsError, loading: labelsLoading, reload: reloadLabels } = useLabels()

    const [values, setValues] = useState<FormValues>(() => toFormValues(profile))
    const [errors, setErrors] = useState<FormErrors>({})
    const [apiMessage, setApiMessage] = useState('')
    const [consentRequired, setConsentRequired] = useState(false)
    const [busy, setBusy] = useState(false)

    const update = <K extends keyof FormValues>(field: K, value: FormValues[K]) => {
        setValues((current) => ({ ...current, [field]: value }))
        setErrors((current) => ({ ...current, [field]: undefined }))
    }

    // Listy (języki, etykiety) zmieniamy funkcyjnie na podstawie aktualnego stanu
    const updateList = (field: 'languages' | 'labels', change: (current: string[]) => string[]) => {
        setValues((current) => ({ ...current, [field]: change(current[field]) }))
        setErrors((current) => ({ ...current, [field]: undefined }))
    }

    const isNeed = (code: string) => byCode.get(code)?.type === 'NEED'

    // Zapis: PUT/POST zawsze z PEŁNYM obiektem (pominięte pole backend by wyczyścił)
    const save = async (formValues: FormValues) => {
        const common = {
            displayName: formValues.displayName.trim(),
            birthYear: formValues.birthYear.trim() ? Number(formValues.birthYear) : null,
            maxBudget: formValues.maxBudget.trim() ? Number(formValues.maxBudget.trim().replace(',', '.')) : null,
            languages: formValues.languages,
            labels: formValues.labels,
            note: formValues.note.trim() ? formValues.note.trim() : null,
        }

        setBusy(true)
        setApiMessage('')
        try {
            let saved: Profile
            if (isSelf) {
                saved = await updateOwnProfile({ ...common, needsVisibleToGroups: formValues.needsVisibleToGroups })
            } else if (profile) {
                saved = await updateDependent(profile.id, { ...common, relation: formValues.relation as Relation })
            } else {
                saved = await createDependent({ ...common, relation: formValues.relation as Relation })
            }
            onSaved(saved)
        } catch (err) {
            handleSaveError(toApiError(err), formValues)
            setBusy(false)
        }
    }

    const handleSaveError = (error: ApiError, formValues: FormValues) => {
        if (error.code === 'HEALTH_DATA_CONSENT_REQUIRED') {
            setConsentRequired(true)
            return
        }
        if (error.code === 'UNKNOWN_LABELS') {
            // Usuwamy z formularza etykiety, których nie ma już w słowniku
            const invalid = new Set(error.invalidLabels)
            setValues({ ...formValues, labels: formValues.labels.filter((code) => !invalid.has(code)) })
            setApiMessage(
                `${invalid.size} wybranych etykiet nie ma już w słowniku – usunęliśmy je z formularza. Zapisz ponownie.`
            )
            return
        }
        if (error.code === VALIDATION_ERROR) {
            setApiMessage(`${describeApiError(error)} Sprawdź: ${describeFieldErrors(error).join(', ')}.`)
            return
        }
        if (error.code === 'INVALID_BIRTH_YEAR') {
            setErrors((current) => ({ ...current, birthYear: describeApiError(error) }))
            return
        }
        setApiMessage(describeApiError(error))
    }

    const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        const found = validate(values, isSelf)
        setErrors(found)
        if (Object.keys(found).length > 0) {
            setApiMessage('Popraw zaznaczone pola.')
            return
        }
        void save(values)
    }

    // Zgoda → POST /api/me/consents/health-data → ponowny zapis
    const giveConsentAndSave = async () => {
        setBusy(true)
        try {
            await giveHealthDataConsent()
            onConsentGiven()
            setConsentRequired(false)
            await save(values)
        } catch (err) {
            setApiMessage(describeApiError(err))
            setBusy(false)
        }
    }

    // Alternatywa: zapis bez etykiet NEED (bez zgody)
    const saveWithoutNeeds = () => {
        const withoutNeeds = { ...values, labels: values.labels.filter((code) => !isNeed(code)) }
        setValues(withoutNeeds)
        setConsentRequired(false)
        void save(withoutNeeds)
    }

    return (
        <form className="ui-form profile-form" onSubmit={handleSubmit} noValidate>
            {/* PODSTAWOWE DANE */}
            <div className="profile-form-grid">
                <div className="form-field">
                    <label htmlFor="pf-name">
                        <UserRound size={16} />
                        Nazwa profilu
                    </label>
                    <input
                        id="pf-name"
                        type="text"
                        value={values.displayName}
                        maxLength={MAX_NAME_LENGTH}
                        placeholder={isSelf ? 'Np. Ania' : 'Np. Zosia'}
                        onChange={(e) => update('displayName', e.target.value)}
                        aria-invalid={Boolean(errors.displayName)}
                    />
                    {errors.displayName && <span className="ui-field-error">{errors.displayName}</span>}
                </div>

                {!isSelf && (
                    <div className="form-field">
                        <label htmlFor="pf-relation">
                            <Users size={16} />
                            Kim jest ta osoba?
                        </label>
                        <select
                            id="pf-relation"
                            value={values.relation}
                            onChange={(e) => update('relation', e.target.value as Relation | '')}
                            aria-invalid={Boolean(errors.relation)}
                        >
                            <option value="">Wybierz…</option>
                            {(Object.keys(RELATION_LABELS) as Relation[]).map((relation) => (
                                <option key={relation} value={relation}>
                                    {RELATION_LABELS[relation]}
                                </option>
                            ))}
                        </select>
                        {errors.relation && <span className="ui-field-error">{errors.relation}</span>}
                    </div>
                )}

                <div className="form-field">
                    <label htmlFor="pf-year">
                        <CalendarDays size={16} />
                        Rok urodzenia
                    </label>
                    <input
                        id="pf-year"
                        type="text"
                        inputMode="numeric"
                        maxLength={4}
                        placeholder="Np. 1990"
                        value={values.birthYear}
                        onChange={(e) => update('birthYear', e.target.value)}
                        aria-invalid={Boolean(errors.birthYear)}
                    />
                    {errors.birthYear ? (
                        <span className="ui-field-error">{errors.birthYear}</span>
                    ) : (
                        <span className="ui-field-hint">
                            {isSelf ? 'Opcjonalnie.' : 'Zalecane – część wydarzeń ma minimalny wiek.'}
                        </span>
                    )}
                </div>

                <div className="form-field">
                    <label htmlFor="pf-budget">
                        <Wallet size={16} />
                        Maksymalny budżet na osobę (zł)
                    </label>
                    <input
                        id="pf-budget"
                        type="text"
                        inputMode="decimal"
                        placeholder="Puste = nie podano"
                        value={values.maxBudget}
                        onChange={(e) => update('maxBudget', e.target.value)}
                        aria-invalid={Boolean(errors.maxBudget)}
                    />
                    {errors.maxBudget ? (
                        <span className="ui-field-error">{errors.maxBudget}</span>
                    ) : (
                        <span className="ui-field-hint">0 zł = tylko bezpłatne. Puste pole = bez limitu.</span>
                    )}
                </div>
            </div>

            {/* JĘZYKI */}
            <section className="profile-form-section">
                <h3>
                    <Languages size={16} />
                    Języki
                </h3>
                <p className="ui-muted">W jakich językach wydarzenie będzie zrozumiałe?</p>
                <LanguagePicker selected={values.languages} onChange={(change) => updateList('languages', change)} />
            </section>

            {/* ETYKIETY */}
            <section className="profile-form-section">
                <h3>
                    <Tags size={16} />
                    Zainteresowania, potrzeby i preferencje
                </h3>

                {labelsLoading && (
                    <div className="ui-loading small">
                        <span className="ui-spinner" />
                        Wczytuję listę…
                    </div>
                )}

                {labelsError && (
                    <div className="ui-alert error" role="alert">
                        <CircleAlert size={17} />
                        <div>
                            Nie udało się pobrać listy zainteresowań. {describeApiError(labelsError)}
                            <br />
                            <button type="button" className="text-button" onClick={reloadLabels}>
                                <RefreshCw size={13} /> Spróbuj ponownie
                            </button>
                        </div>
                    </div>
                )}

                {!labelsLoading && !labelsError && (
                    <ProfileLabels
                        labels={dictionary}
                        selected={values.labels}
                        onChange={(change) => updateList('labels', change)}
                        hasHealthConsent={hasHealthConsent}
                    />
                )}
            </section>

            {/* WIDOCZNOŚĆ POTRZEB – tylko profil własny */}
            {isSelf && (
                <section className="profile-form-section">
                    <label className="ui-switch">
                        <input
                            type="checkbox"
                            checked={values.needsVisibleToGroups}
                            onChange={(e) => update('needsVisibleToGroups', e.target.checked)}
                        />
                        <span>
                            <strong>Pokazuj moje potrzeby członkom grup</strong>
                            Gdy wyłączone, i tak uwzględnimy je przy planowaniu wspólnych wyjść, ale nikt nie
                            zobaczy, czyje są.
                        </span>
                    </label>
                </section>
            )}

            {/* NOTATKA */}
            <section className="profile-form-section">
                <div className="form-field">
                    <label htmlFor="pf-note">
                        <NotebookPen size={16} />
                        Notatka (opcjonalnie)
                    </label>
                    <textarea
                        id="pf-note"
                        value={values.note}
                        maxLength={MAX_NOTE_LENGTH}
                        onChange={(e) => update('note', e.target.value)}
                        aria-invalid={Boolean(errors.note)}
                    />
                    <span className="ui-field-hint">
                        {values.note.length}/{MAX_NOTE_LENGTH} · Notatka nie wpływa na dopasowanie wydarzeń.
                        {!isSelf && ' Zobaczą ją członkowie grup, do których dodasz tę osobę.'}
                    </span>
                </div>
            </section>

            {consentRequired && (
                <HealthConsent
                    onConsent={giveConsentAndSave}
                    confirmLabel="Wyrażam zgodę i zapisuję"
                    onDecline={saveWithoutNeeds}
                    declineLabel="Zapisz bez potrzeb zdrowotnych"
                    busy={busy}
                />
            )}

            {apiMessage && (
                <div className="ui-alert error" role="alert">
                    <CircleAlert size={17} />
                    {apiMessage}
                </div>
            )}

            <div className="profile-form-footer">
                <button type="button" className="ui-button-outline" onClick={onClose} disabled={busy}>
                    Anuluj
                </button>
                {!consentRequired && (
                    <button type="submit" className="submit-button" disabled={busy}>
                        {busy ? 'Zapisuję…' : profile ? 'Zapisz zmiany' : 'Utwórz profil'}
                    </button>
                )}
            </div>
        </form>
    )
}

export default ProfileForm
