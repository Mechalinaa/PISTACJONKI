import { useState } from 'react'
import { CircleCheck, Plus, Search, Users } from 'lucide-react'

import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { useAuth } from '../../auth/useAuth'
import { fetchGroups } from '../services/groupsService'
import GroupCard from './GroupCard'
import GroupDetails from './GroupDetails'
import GroupForm from './GroupForm'
import { useTranslation } from 'react-i18next'

type GroupsTabProps = {
    // Dawne propsy dołączania kodem – dołączanie do grup zostało wyłączone (zostają dla zgodności wywołań)
    pendingJoinCode?: string | null
    onPendingJoinHandled?: () => void
    // „Znajdź wydarzenia dla grupy” – id grupy (planowanie dnia dopasowane do wszystkich członków)
    onFindForGroup?: (groupId: string) => void
}

// Zakładka „Moje grupy”: lista, tworzenie i szczegóły grupy (bez dołączania kodem)
function GroupsTab({ onFindForGroup }: GroupsTabProps) {
    const { t } = useTranslation()
    const { me } = useAuth()
    const groups = useApiData(me ? `groups:${me.id}` : null, fetchGroups)

    const [openGroupId, setOpenGroupId] = useState<string | null>(null)
    const [creating, setCreating] = useState(false)
    const [message, setMessage] = useState('')

    if (openGroupId) {
        return (
            <GroupDetails
                key={openGroupId}
                groupId={openGroupId}
                onBack={() => setOpenGroupId(null)}
                onGroupsChanged={groups.reload}
                onGroupClosed={(text) => {
                    setOpenGroupId(null)
                    setMessage(text)
                    groups.reload()
                }}
            />
        )
    }

    const list = groups.data ?? []

    return (
        <div className="groups-tab">
            {message && (
                <div className="ui-alert success" role="status">
                    <CircleCheck size={17} />
                    {message}
                </div>
            )}

            <div className="ui-section-heading">
                <div>
                    <h2>{t('groups.myGroups')}</h2>
                </div>

                <button type="button" className="submit-button groups-big-button" onClick={() => setCreating(true)}>
                    <Plus size={16} />
                    {t('groups.create')}
                </button>
            </div>

            {groups.loading && !groups.data && <LoadingBox text={t('groups.loading')} />}
            {groups.error && <ErrorBox error={groups.error} onRetry={groups.reload} />}

            {groups.data && list.length === 0 && (
                <div className="ui-empty">
                    <div className="empty-icon">
                        <Users size={24} />
                    </div>
                    <h3>{t('groups.emptyTitle')}</h3>
                    <p>{t('groups.emptyText')}</p>
                </div>
            )}

            {list.length > 0 && (
                <div className="groups-grid">
                    {list.map((group) => (
                        <div key={group.id} className="group-item">
                            <GroupCard group={group} onOpen={() => setOpenGroupId(group.id)} />
                            {onFindForGroup && (
                                <button
                                    type="button"
                                    className="group-find-button"
                                    onClick={() => onFindForGroup(group.id)}
                                >
                                    <Search size={20} aria-hidden="true" />
                                    {t('groups.findEvents')}
                                </button>
                            )}
                        </div>
                    ))}
                </div>
            )}

            {creating && (
                <GroupForm
                    mode="create"
                    onClose={() => setCreating(false)}
                    onSaved={(group) => {
                        setCreating(false)
                        groups.reload()
                        setOpenGroupId(group.id)
                    }}
                />
            )}
        </div>
    )
}

export default GroupsTab
