import { useState } from 'react'
import { CircleCheck, Plus, Users } from 'lucide-react'

import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { useAuth } from '../../auth/useAuth'
import { fetchGroups } from '../services/groupsService'
import GroupCard from './GroupCard'
import GroupDetails from './GroupDetails'
import GroupForm from './GroupForm'
import JoinGroup from './JoinGroup'

type GroupsTabProps = {
    pendingJoinCode: string | null // kod z linku /join/KOD
    onPendingJoinHandled: () => void // kod z linku został użyty (albo okazał się nieważny)
}

// Zakładka „Moje grupy”: lista, tworzenie, dołączanie kodem i szczegóły grupy
function GroupsTab({ pendingJoinCode, onPendingJoinHandled }: GroupsTabProps) {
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

            <JoinGroup
                initialCode={pendingJoinCode}
                myGroupIds={list.map((group) => group.id)}
                onJoined={() => groups.reload()}
                onOpenGroup={setOpenGroupId}
                onPendingJoinHandled={onPendingJoinHandled}
            />

            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">MOJE GRUPY</span>
                    <h2>Planujcie razem</h2>
                    <p>W grupie łączymy zainteresowania i potrzeby wszystkich osób.</p>
                </div>

                <button type="button" className="submit-button" onClick={() => setCreating(true)}>
                    <Plus size={16} />
                    Utwórz grupę
                </button>
            </div>

            {groups.loading && !groups.data && <LoadingBox text="Wczytuję grupy…" />}
            {groups.error && <ErrorBox error={groups.error} onRetry={groups.reload} />}

            {groups.data && list.length === 0 && (
                <div className="ui-empty">
                    <div className="empty-icon">
                        <Users size={24} />
                    </div>
                    <h3>Nie należysz jeszcze do żadnej grupy</h3>
                    <p>Utwórz grupę dla rodziny lub znajomych albo dołącz do istniejącej kodem zaproszenia.</p>
                </div>
            )}

            {list.length > 0 && (
                <div className="groups-grid">
                    {list.map((group) => (
                        <GroupCard key={group.id} group={group} onOpen={() => setOpenGroupId(group.id)} />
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
