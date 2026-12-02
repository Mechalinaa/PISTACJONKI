import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, UserRound } from 'lucide-react'

import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { fetchOwnProfile, updateOwnProfile } from '../../profiles/services/profilesService'
import { MAX_NAME_LENGTH } from '../../profiles/utils/profileUtils'
import { useTranslation } from 'react-i18next'

type EditNameModalProps = {
    currentName: string
    onSaved: () => Promise<void> // np. odświeżenie danych konta (imię w Sidebarze i na stronie)
    onClose: () => void
}

// Edycja imienia wyświetlanego w SmartApp (pole displayName profilu własnego).
// PUT /api/me/profile to PEŁNA zamiana – dlatego najpierw pobieramy aktualny profil
// i zmieniamy w nim tylko imię, a wszystkie pozostałe pola wysyłamy bez zmian.
function EditNameModal({ currentName, onSaved, onClose }: EditNameModalProps) {
    const { t } = useTranslation()
    const [name, setName] = useState(currentName)
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        if (busy) return // blokada wielokrotnego wysłania

        const trimmed = name.trim()
        if (!trimmed) {
            setError(t('account.editName.required'))
            return
        }
        if (trimmed.length > MAX_NAME_LENGTH) {
            setError(t('account.editName.tooLong', { max: MAX_NAME_LENGTH }))
            return
        }

        setBusy(true)
        setError('')
        try {
            const profile = await fetchOwnProfile()
            await updateOwnProfile({
                displayName: trimmed,
                // pozostałe pola – dokładnie takie, jakie są zapisane
                birthYear: profile.birthYear,
                maxBudget: profile.maxBudget,
                languages: profile.languages,
                labels: profile.labels,
                note: profile.note,
                needsVisibleToGroups: profile.needsVisibleToGroups ?? false,
            })
            await onSaved()
        } catch (err) {
            // Modal zostaje otwarty, wpisana wartość też
            setError(describeApiError(err))
            setBusy(false)
        }
    }

    return (
        <Modal title={t('account.editName.title')} onClose={busy ? () => {} : onClose}>
            <form className="ui-form edit-name-form" onSubmit={handleSubmit} noValidate>
                <p className="ui-muted">
                    {t('account.editName.hint')}
                </p>

                <div className="form-field">
                    <label htmlFor="edit-name">
                        <UserRound size={16} />
                        {t('account.editName.label')}
                    </label>
                    <input
                        id="edit-name"
                        type="text"
                        value={name}
                        maxLength={MAX_NAME_LENGTH}
                        autoComplete="given-name"
                        autoFocus
                        disabled={busy}
                        onChange={(e) => {
                            setName(e.target.value)
                            setError('')
                        }}
                        aria-invalid={Boolean(error)}
                    />
                </div>

                {error && (
                    <div className="ui-alert error" role="alert">
                        <CircleAlert size={17} />
                        {error}
                    </div>
                )}

                <div className="edit-name-actions">
                    <button type="button" className="ui-button-outline" onClick={onClose} disabled={busy}>
                        {t('common.cancel')}
                    </button>
                    <button type="submit" className="submit-button" disabled={busy}>
                        {busy ? t('common.saving') : t('common.saveChanges')}
                    </button>
                </div>
            </form>
        </Modal>
    )
}

export default EditNameModal
