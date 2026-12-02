import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, UserRound } from 'lucide-react'

import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { fetchOwnProfile, updateOwnProfile } from '../../profiles/services/profilesService'
import { MAX_NAME_LENGTH } from '../../profiles/utils/profileUtils'

type EditNameModalProps = {
    currentName: string
    onSaved: () => Promise<void> // np. odświeżenie danych konta (imię w Sidebarze i na stronie)
    onClose: () => void
}

// Edycja imienia wyświetlanego w SmartApp (pole displayName profilu własnego).
// PUT /api/me/profile to PEŁNA zamiana – dlatego najpierw pobieramy aktualny profil
// i zmieniamy w nim tylko imię, a wszystkie pozostałe pola wysyłamy bez zmian.
function EditNameModal({ currentName, onSaved, onClose }: EditNameModalProps) {
    const [name, setName] = useState(currentName)
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        if (busy) return // blokada wielokrotnego wysłania

        const trimmed = name.trim()
        if (!trimmed) {
            setError('Podaj imię.')
            return
        }
        if (trimmed.length > MAX_NAME_LENGTH) {
            setError(`Imię może mieć maksymalnie ${MAX_NAME_LENGTH} znaków.`)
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
        <Modal title="Edytuj dane profilu" onClose={busy ? () => {} : onClose}>
            <form className="ui-form edit-name-form" onSubmit={handleSubmit} noValidate>
                <p className="ui-muted">
                    Zmiana dotyczy imienia wyświetlanego w GdańskSięDzieje – w menu, na Twoim koncie i w grupach.
                </p>

                <div className="form-field">
                    <label htmlFor="edit-name">
                        <UserRound size={16} />
                        Imię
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
                        Anuluj
                    </button>
                    <button type="submit" className="submit-button" disabled={busy}>
                        {busy ? 'Zapisuję…' : 'Zapisz zmiany'}
                    </button>
                </div>
            </form>
        </Modal>
    )
}

export default EditNameModal
