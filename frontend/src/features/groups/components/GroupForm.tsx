import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, Users } from 'lucide-react'

import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { createGroup, renameGroup } from '../services/groupsService'
import type { GroupDetails } from '../types/group'

// Backend: GroupNameRequest – @NotBlank @Size(max = 100)
const MAX_GROUP_NAME = 100

type GroupFormProps =
    | { mode: 'create'; onSaved: (group: GroupDetails) => void; onClose: () => void }
    | { mode: 'rename'; groupId: string; currentName: string; onSaved: (group: GroupDetails) => void; onClose: () => void }

// Tworzenie grupy (POST /api/groups) albo zmiana nazwy (PATCH /api/groups/{id})
function GroupForm(props: GroupFormProps) {
    const [name, setName] = useState(props.mode === 'rename' ? props.currentName : '')
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        const trimmed = name.trim()
        if (!trimmed) {
            setError('Podaj nazwę grupy.')
            return
        }
        if (trimmed.length > MAX_GROUP_NAME) {
            setError(`Nazwa może mieć maksymalnie ${MAX_GROUP_NAME} znaków.`)
            return
        }

        setBusy(true)
        setError('')
        try {
            const group =
                props.mode === 'create' ? await createGroup(trimmed) : await renameGroup(props.groupId, trimmed)
            props.onSaved(group)
        } catch (err) {
            setError(describeApiError(err))
            setBusy(false)
        }
    }

    return (
        <Modal title={props.mode === 'create' ? 'Nowa grupa' : 'Zmień nazwę grupy'} onClose={props.onClose}>
            <form className="ui-form" onSubmit={handleSubmit} noValidate>
                <div className="form-field">
                    <label htmlFor="group-name">
                        <Users size={16} />
                        Nazwa grupy
                    </label>
                    <input
                        id="group-name"
                        type="text"
                        value={name}
                        maxLength={MAX_GROUP_NAME}
                        placeholder="Np. Rodzina, Znajomi z pracy"
                        onChange={(e) => {
                            setName(e.target.value)
                            setError('')
                        }}
                        aria-invalid={Boolean(error)}
                        autoFocus
                    />
                    {props.mode === 'create' && (
                        <span className="ui-field-hint">
                            Zostaniesz właścicielem grupy. Innych zaprosisz kodem zaproszenia.
                        </span>
                    )}
                </div>

                {error && (
                    <div className="ui-alert error" role="alert">
                        <CircleAlert size={17} />
                        {error}
                    </div>
                )}

                <div className="profile-form-footer">
                    <button type="button" className="ui-button-outline" onClick={props.onClose} disabled={busy}>
                        Anuluj
                    </button>
                    <button type="submit" className="submit-button" disabled={busy}>
                        {busy ? 'Zapisuję…' : props.mode === 'create' ? 'Utwórz grupę' : 'Zapisz nazwę'}
                    </button>
                </div>
            </form>
        </Modal>
    )
}

export default GroupForm
