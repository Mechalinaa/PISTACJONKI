import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, UserPlus } from 'lucide-react'

import { describeApiError } from '../../../services/apiErrors'
import type { Profile } from '../../profiles/types/profile'
import { relationLabel } from '../../profiles/utils/profileUtils'
import { addDependentToGroup } from '../services/groupsService'
import type { GroupDetails } from '../types/group'
import { useTranslation } from 'react-i18next'

type AddDependentToGroupProps = {
    groupId: string
    availableDependents: Profile[] // moi podopieczni, których jeszcze nie ma w grupie
    onAdded: (group: GroupDetails) => void
}

// Dodanie WŁASNEGO podopiecznego do grupy (POST /api/groups/{id}/members)
function AddDependentToGroup({ groupId, availableDependents, onAdded }: AddDependentToGroupProps) {
    const { t } = useTranslation()
    const [selectedId, setSelectedId] = useState('')
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        if (!selectedId) {
            setError(t('groups.addDependent.choosePerson'))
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
                {t('groups.addDependent.title')}
            </h3>
            <p className="ui-muted">
                {t('groups.addDependent.hint')}
            </p>

            <form className="ui-form add-dependent-form" onSubmit={handleSubmit} noValidate>
                <div className="form-field">
                    <select
                        value={selectedId}
                        aria-label={t('groups.addDependent.person')}
                        onChange={(e) => {
                            setSelectedId(e.target.value)
                            setError('')
                        }}
                    >
                        <option value="">{t('groups.addDependent.placeholder')}</option>
                        {availableDependents.map((dependent) => (
                            <option key={dependent.id} value={dependent.id}>
                                {dependent.displayName}
                                {dependent.relation ? ` (${relationLabel(dependent.relation)})` : ''}
                            </option>
                        ))}
                    </select>
                </div>
                <button type="submit" className="submit-button" disabled={busy}>
                    {busy ? t('groups.addDependent.adding') : t('groups.addDependent.add')}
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
