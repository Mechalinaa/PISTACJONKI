import { useCallback, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { ChevronDown, CircleAlert, HeartPulse, Info, MessageSquareText, SlidersHorizontal, Sparkles, UserRound } from 'lucide-react'

import Modal from '../../../components/Modal'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { ApiError, VALIDATION_ERROR, toApiError } from '../../../services/apiClient'
import { describeApiError, describeFieldErrors } from '../../../services/apiErrors'
import { giveHealthDataConsent } from '../../auth/accountService'
import { useLabels } from '../hooks/useLabels'
import {
    createDependent,
    fetchDependent,
    fetchOwnProfile,
    updateDependent,
    updateOwnProfile,
} from '../services/profilesService'
import type { Label, LabelType, Profile, ProfileTarget, Relation } from '../types/profile'
import {
    MAX_LABELS,
    MAX_NAME_LENGTH,
    MAX_NOTE_LENGTH,
    MIN_BIRTH_YEAR,
    PROFILE_LANGUAGES,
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
        content = <LoadingBox text="Wczytuję profil…" />
    } else if (target.type !== 'newDependent' && (error || !profile)) {
        content = <ErrorBox error={error} onRetry={reload} />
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

// Pola formularza. Budżetu i notatki profilu własnego celowo nie ma w interfejsie.
interface FormValues {
    displayName: string
    relation: Relation | ''
    birthYear: string // tekst – zamieniamy na liczbę/null przy zapisie
    languages: string[]
    labels: string[]
    needsVisibleToGroups: boolean
    note: string // tylko podopieczny: informacja dla członków grup
}

type FormErrors = Partial<Record<keyof FormValues, string>>

function toFormValues(profile: Profile | null): FormValues {
    return {
        displayName: profile?.displayName ?? '',
        relation: profile?.relation ?? '',
        birthYear: profile?.birthYear?.toString() ?? '',
        // Zostawiamy tylko języki dostępne w aplikacji (pl, en, uk)
        languages: (profile?.languages ?? []).filter((code) => code in PROFILE_LANGUAGES),
        labels: profile?.labels ?? [],
        needsVisibleToGroups: profile?.needsVisibleToGroups ?? false,
        note: profile?.note ?? '',
    }
}

function validate(values: FormValues, isSelf: boolean): FormErrors {
    const errors: FormErrors = {}
    const currentYear = new Date().getFullYear()

    const name = values.displayName.trim()
    if (!name) errors.displayName = 'Podaj imię lub nazwę profilu.'
    else if (name.length > MAX_NAME_LENGTH) errors.displayName = `Maksymalnie ${MAX_NAME_LENGTH} znaków.`

    if (!isSelf && !values.relation) errors.relation = 'Wybierz, kim jest ta osoba.'

    const year = values.birthYear.trim()
    if (year && (!/^\d{4}$/.test(year) || Number(year) < MIN_BIRTH_YEAR || Number(year) > currentYear)) {
        errors.birthYear = `Podaj rok od ${MIN_BIRTH_YEAR} do ${currentYear}.`
    }

    if (values.labels.length > MAX_LABELS) errors.labels = `Maksymalnie ${MAX_LABELS} etykiet.`
    if (!isSelf && values.note.length > MAX_NOTE_LENGTH) errors.note = `Maksymalnie ${MAX_NOTE_LENGTH} znaków.`

    return errors
}

function ProfileEditor({ isSelf, profile, hasHealthConsent, onSaved, onConsentGiven, onClose }: ProfileEditorProps) {
    const labelsState = useLabels()
    const { byCode } = labelsState

    const [values, setValues] = useState<FormValues>(() => toFormValues(profile))
    const [errors, setErrors] = useState<FormErrors>({})
    const [apiMessage, setApiMessage] = useState('')
    const [consentRequired, setConsentRequired] = useState(false)
    const [busy, setBusy] = useState(false)

    const labelsOfType = (type: LabelType): Label[] => labelsState.labels.filter((label) => label.type === type)
    const isNeed = (code: string) => byCode.get(code)?.type === 'NEED'
    const selectedNeedCount = values.labels.filter(isNeed).length

    // Sekcja potrzeb jest zwinięta, dopóki profil nie ma żadnych potrzeb
    // (kody etykiet mają stały format „typ.nazwa”, np. need.wheelchair)
    const [needsOpen, setNeedsOpen] = useState(() => (profile?.labels ?? []).some((code) => code.startsWith('need.')))

    const update = <K extends keyof FormValues>(field: K, value: FormValues[K]) => {
        setValues((current) => ({ ...current, [field]: value }))
        setErrors((current) => ({ ...current, [field]: undefined }))
    }

    // Listy (języki, etykiety) zmieniamy funkcyjnie na podstawie aktualnego stanu
    const updateList = (field: 'languages' | 'labels', change: (current: string[]) => string[]) => {
        setValues((current) => ({ ...current, [field]: change(current[field]) }))
        setErrors((current) => ({ ...current, [field]: undefined }))
    }

    // Zapis: PUT/POST zawsze z PEŁNYM obiektem wymaganym przez API.
    // Budżetu nie ma w formularzu, ale PUT to pełna zamiana – odsyłamy zapisaną wartość,
    // żeby edycja profilu jej nie kasowała (Odkrywaj używa jej jako limitu z profilu).
    const save = async (formValues: FormValues) => {
        const common = {
            displayName: formValues.displayName.trim(),
            birthYear: formValues.birthYear.trim() ? Number(formValues.birthYear) : null,
            maxBudget: profile?.maxBudget ?? null,
            languages: formValues.languages,
            labels: formValues.labels,
        }

        setBusy(true)
        setApiMessage('')
        try {
            let saved: Profile
            if (isSelf) {
                // Notatki profilu własnego nie ma w formularzu – odsyłamy zapisaną bez zmian
                saved = await updateOwnProfile({
                    ...common,
                    note: profile?.note ?? null,
                    needsVisibleToGroups: formValues.needsVisibleToGroups,
                })
            } else {
                const dependent = {
                    ...common,
                    relation: formValues.relation as Relation,
                    note: formValues.note.trim() ? formValues.note.trim() : null,
                }
                saved = profile ? await updateDependent(profile.id, dependent) : await createDependent(dependent)
            }
            onSaved(saved)
        } catch (err) {
            handleSaveError(toApiError(err), formValues)
            setBusy(false)
        }
    }

    const handleSaveError = (error: ApiError, formValues: FormValues) => {
        if (error.code === 'HEALTH_DATA_CONSENT_REQUIRED') {
            setNeedsOpen(true)
            setConsentRequired(true)
            return
        }
        if (error.code === 'UNKNOWN_LABELS') {
            // Usuwamy z formularza etykiety, których nie ma już w słowniku
            const invalid = new Set(error.invalidLabels)
            setValues({ ...formValues, labels: formValues.labels.filter((code) => !invalid.has(code)) })
            setApiMessage(`${invalid.size} wybranych opcji nie ma już na liście – usunęliśmy je. Zapisz ponownie.`)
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

    // Alternatywa bez zgody: zapis bez potrzeb zdrowotnych
    const saveWithoutNeeds = () => {
        const withoutNeeds = { ...values, labels: values.labels.filter((code) => !isNeed(code)) }
        setValues(withoutNeeds)
        setConsentRequired(false)
        void save(withoutNeeds)
    }

    const labelsUnavailable = labelsState.loading || labelsState.error

    return (
        <form className="ui-form profile-form" onSubmit={handleSubmit} noValidate>
            {/* 1. PODSTAWOWE INFORMACJE */}
            <section className="profile-form-section first">
                <SectionTitle icon={<UserRound size={16} />} title={isSelf ? 'O Tobie' : 'O tej osobie'} />

                <div className={`profile-form-grid ${isSelf ? '' : 'three'}`}>
                    <div className="form-field">
                        <label htmlFor="pf-name">{isSelf ? 'Imię' : 'Imię lub nazwa'}</label>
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
                            <label htmlFor="pf-relation">Kim jest ta osoba?</label>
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
                        <label htmlFor="pf-year">Rok urodzenia {isSelf && <span className="optional">(opcjonalnie)</span>}</label>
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
                        {errors.birthYear && <span className="ui-field-error">{errors.birthYear}</span>}
                    </div>
                </div>

                <p className="ui-field-hint">
                    {isSelf
                        ? 'Wiek pomaga dobrać wydarzenia z ograniczeniem wiekowym.'
                        : 'Rok urodzenia jest zalecany – część wydarzeń ma minimalny wiek uczestników.'}
                </p>

                <div className="profile-form-subsection">
                    <span className="profile-form-label">Języki</span>
                    <p className="ui-muted">W jakich językach wydarzenie będzie zrozumiałe?</p>
                    <LanguagePicker selected={values.languages} onChange={(change) => updateList('languages', change)} />
                </div>
            </section>

            {labelsUnavailable ? (
                <section className="profile-form-section">
                    {labelsState.loading ? (
                        <LoadingBox text="Wczytuję listę zainteresowań…" />
                    ) : (
                        <ErrorBox error={labelsState.error} onRetry={labelsState.reload} />
                    )}
                </section>
            ) : (
                <>
                    {/* 2. ZAINTERESOWANIA */}
                    <section className="profile-form-section">
                        <SectionTitle
                            icon={<Sparkles size={16} />}
                            title="Zainteresowania"
                            description="Co lubisz robić? Na tej podstawie dobieramy wydarzenia."
                        />
                        <ProfileLabels
                            labels={labelsOfType('INTEREST')}
                            selected={values.labels}
                            onChange={(change) => updateList('labels', change)}
                            initialVisible={11}
                        />
                    </section>

                    {/* 3. PREFERENCJE */}
                    <section className="profile-form-section">
                        <SectionTitle
                            icon={<SlidersHorizontal size={16} />}
                            title="Preferencje"
                            description="Miękkie wskazówki – wpływają na kolejność propozycji, nie wykluczają wydarzeń."
                        />
                        <ProfileLabels
                            labels={labelsOfType('PREFERENCE')}
                            selected={values.labels}
                            onChange={(change) => updateList('labels', change)}
                        />
                    </section>

                    {/* 4. POTRZEBY (dane o zdrowiu) – zwijane */}
                    <section className="profile-form-section">
                        <button
                            type="button"
                            className="profile-form-toggle"
                            aria-expanded={needsOpen}
                            onClick={() => setNeedsOpen(!needsOpen)}
                        >
                            <span>
                                <HeartPulse size={16} />
                                Potrzeby i dostępność
                                <span className="optional">(opcjonalnie)</span>
                                {selectedNeedCount > 0 && <span className="ui-badge green">{selectedNeedCount}</span>}
                            </span>
                            <ChevronDown size={17} className="profile-form-chevron" />
                        </button>
                        <p className="ui-muted">Warunki, które muszą być spełnione, np. dostęp bez schodów.</p>

                        {needsOpen && (
                            <div className="profile-form-needs">
                                <div className="ui-alert info">
                                    <Info size={16} />
                                    <span>
                                        To dane o zdrowiu – zapisujemy je tylko za Twoją zgodą
                                        {hasHealthConsent
                                            ? '. Zgodę możesz wycofać w Ustawieniach.'
                                            : ' (zapytamy o nią przy zapisie).'}
                                    </span>
                                </div>

                                <ProfileLabels
                                    labels={labelsOfType('NEED')}
                                    selected={values.labels}
                                    onChange={(change) => updateList('labels', change)}
                                />

                                {isSelf && (
                                    <label className="ui-switch">
                                        <input
                                            type="checkbox"
                                            checked={values.needsVisibleToGroups}
                                            onChange={(e) => update('needsVisibleToGroups', e.target.checked)}
                                        />
                                        <span>
                                            <strong>Pokazuj moje potrzeby członkom grup</strong>
                                            Gdy wyłączone, i tak uwzględnimy je przy wspólnych planach, ale nikt nie
                                            zobaczy, czyje są.
                                        </span>
                                    </label>
                                )}
                            </div>
                        )}
                    </section>
                </>
            )}

            {/* 5. INFORMACJA DLA GRUPY – tylko podopieczny (członkowie grup ją widzą) */}
            {!isSelf && (
                <section className="profile-form-section">
                    <SectionTitle
                        icon={<MessageSquareText size={16} />}
                        title="Informacja dla członków grup"
                        description="Opcjonalnie – np. „boi się ciemności”. Widzą ją osoby z grup, do których dodasz tę osobę."
                    />
                    <div className="form-field">
                        <textarea
                            id="pf-note"
                            aria-label="Informacja dla członków grup"
                            value={values.note}
                            maxLength={MAX_NOTE_LENGTH}
                            onChange={(e) => update('note', e.target.value)}
                            aria-invalid={Boolean(errors.note)}
                        />
                        <span className="ui-field-hint">
                            {values.note.length}/{MAX_NOTE_LENGTH}
                        </span>
                    </div>
                </section>
            )}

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

// Nagłówek sekcji formularza
function SectionTitle({ icon, title, description }: { icon: ReactNode; title: string; description?: string }) {
    return (
        <div className="profile-form-title">
            <h3>
                {icon}
                {title}
            </h3>
            {description && <p className="ui-muted">{description}</p>}
        </div>
    )
}

export default ProfileForm
