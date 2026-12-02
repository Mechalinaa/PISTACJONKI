import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, Users } from 'lucide-react'

import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { createGroup, renameGroup } from '../services/groupsService'
import type { GroupDetails } from '../types/group'
import { useTranslation } from 'react-i18next'

// Backend: GroupNameRequest – @NotBlank @Size(max = 100)
const MAX_GROUP_NAME = 100

type GroupFormProps =
    | { mode: 'create'; onSaved: (group: GroupDetails) => void; onClose: () => void }
    | { mode: 'rename'; groupId: string; currentName: string; onSaved: (group: GroupDetails) => void; onClose: () => void }

// Tworzenie grupy (POST /api/groups) albo zmiana nazwy (PATCH /api/groups/{id})
function GroupForm(props: GroupFormProps) {
    const { t } = useTranslation()
    const [name, setName] = useState(props.mode === 'rename' ? props.currentName : '')
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        const trimmed = name.trim()
        if (!trimmed) {
            setError(t('groups.form.required'))
            return
        }
        if (trimmed.length > MAX_GROUP_NAME) {
            setError(t('groups.form.tooLong', { max: MAX_GROUP_NAME }))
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
        <Modal title={props.mode === 'create' ? t('groups.form.newTitle') : t('groups.form.renameTitle')} onClose={props.onClose}>
            <form className="ui-form" onSubmit={handleSubmit} noValidate>
                <div className="form-field">
                    <label htmlFor="group-name">
                        <Users size={16} />
                        {t('errors.fields.name')}
                    </label>
                    <input
                        id="group-name"
                        type="text"
                        value={name}
                        maxLength={MAX_GROUP_NAME}
                        placeholder={t('groups.form.placeholder')}
                        onChange={(e) => {
                            setName(e.target.value)
                            setError('')
                        }}
                        aria-invalid={Boolean(error)}
                        autoFocus
                    />
                    {props.mode === 'create' && (
                        <span className="ui-field-hint">
                            {t('groups.form.ownerHint')}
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
                        {t('common.cancel')}
                    </button>
                    <button type="submit" className="submit-button" disabled={busy}>
                        {busy ? t('common.saving') : props.mode === 'create' ? t('groups.create') : t('groups.form.saveName')}
                    </button>
                </div>
            </form>
        </Modal>
    )
}

export default GroupForm
