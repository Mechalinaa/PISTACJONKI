import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, UserPlus } from 'lucide-react'

import { describeApiError } from '../../../services/apiErrors'
import type { Profile } from '../../profiles/types/profile'
import { RELATION_LABELS } from '../../profiles/utils/profileUtils'
import { addDependentToGroup } from '../services/groupsService'
import type { GroupDetails } from '../types/group'

type AddDependentToGroupProps = {
    groupId: string
    availableDependents: Profile[] // moi podopieczni, których jeszcze nie ma w grupie
    onAdded: (group: GroupDetails) => void
}

// Dodanie WŁASNEGO podopiecznego do grupy (POST /api/groups/{id}/members)
function AddDependentToGroup({ groupId, availableDependents, onAdded }: AddDependentToGroupProps) {
    const [selectedId, setSelectedId] = useState('')
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        if (!selectedId) {
            setError('Wybierz osobę.')
            return
        }
        setBusy(true)
        setError('')
        try {
            const group = await addDependentToGroup(groupId, selectedId)
            setSelectedId('')
            onAdded(group)
        } catch (err) {
            setError(describeApiError(err))
        } finally {
            setBusy(false)
        }
    }

    return (
        <section className="ui-card add-dependent">
            <h3>
                <UserPlus size={17} />
                Dodaj swojego podopiecznego
            </h3>
            <p className="ui-muted">
                Członkowie grupy zobaczą cały profil podopiecznego (bez możliwości edycji).
            </p>

            <form className="ui-form add-dependent-form" onSubmit={handleSubmit} noValidate>
                <div className="form-field">
                    <select
                        value={selectedId}
                        aria-label="Podopieczny"
                        onChange={(e) => {
                            setSelectedId(e.target.value)
                            setError('')
                        }}
                    >
                        <option value="">Wybierz podopiecznego…</option>
                        {availableDependents.map((dependent) => (
                            <option key={dependent.id} value={dependent.id}>
                                {dependent.displayName}
                                {dependent.relation ? ` (${RELATION_LABELS[dependent.relation]})` : ''}
                            </option>
                        ))}
                    </select>
                </div>
                <button type="submit" className="submit-button" disabled={busy}>
                    {busy ? 'Dodaję…' : 'Dodaj do grupy'}
                </button>
            </form>

            {error && (
                <div className="ui-alert error" role="alert">
                    <CircleAlert size={17} />
                    {error}
                </div>
            )}
        </section>
    )
}

export default AddDependentToGroup
