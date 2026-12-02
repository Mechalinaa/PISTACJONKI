import { useCallback, useState } from 'react'
import { ArrowLeft, CircleCheck, Crown, LogOut, Pencil, Trash2, Users } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { formatDate } from '../../../utils/format'
import { useAuth } from '../../auth/useAuth'
import ProfileForm from '../../profiles/components/ProfileForm'
import { useLabels } from '../../profiles/hooks/useLabels'
import { fetchDependents } from '../../profiles/services/profilesService'
import type { ProfileTarget } from '../../profiles/types/profile'
import { deleteGroup, fetchGroup, leaveGroup, removeGroupMember } from '../services/groupsService'
import type { GroupMember } from '../types/group'
import AddDependentToGroup from './AddDependentToGroup'
import GroupForm from './GroupForm'
import GroupMembers from './GroupMembers'
import { useTranslation } from 'react-i18next'

type GroupDetailsProps = {
    groupId: string
    onBack: () => void
    onGroupsChanged: () => void // odśwież listę grup (nazwa, liczba osób)
    onGroupClosed: (message: string) => void // po wyjściu lub usunięciu grupy
}

type Dialog =
    | { type: 'rename' }
    | { type: 'delete' }
    | { type: 'leave' }
    | { type: 'remove'; member: GroupMember }
    | { type: 'edit'; target: ProfileTarget }
    | null

// Szczegóły grupy: członkowie, zaproszenia i zarządzanie zgodnie z uprawnieniami
function GroupDetails({ groupId, onBack, onGroupsChanged, onGroupClosed }: GroupDetailsProps) {
    const { t } = useTranslation()
    const { me, refreshMe } = useAuth()
    const { byCode } = useLabels()

    const loadGroup = useCallback(() => fetchGroup(groupId), [groupId])
    const group = useApiData(`group:${groupId}`, loadGroup)
    const dependents = useApiData(me ? `dependents:${me.id}` : null, fetchDependents)

    const [dialog, setDialog] = useState<Dialog>(null)
    const [message, setMessage] = useState('')

    const details = group.data

    const backLink = (
        <button type="button" className="text-button group-back" onClick={onBack}>
            <ArrowLeft size={16} />
            {t('groups.details.all')}
        </button>
    )

    if (group.loading && !details) {
        return (
            <div>
                {backLink}
                <LoadingBox text={t('groups.details.loading')} />
            </div>
        )
    }

    if (!details) {
        // 404 = grupa nie istnieje albo nie jestem już jej członkiem
        return (
            <div>
                {backLink}
                <ErrorBox error={group.error} onRetry={group.error?.status === 404 ? undefined : group.reload} />
            </div>
        )
    }

    const isOwner = details.myRole === 'OWNER'
    const memberIds = new Set(details.members.map((member) => member.profileId))
    const availableDependents = (dependents.data ?? []).filter((dependent) => !memberIds.has(dependent.id))
    const myDependentsInGroup = details.members.filter((member) => member.mine && member.kind === 'DEPENDENT')

    const refresh = (text?: string) => {
        if (text) setMessage(text)
        group.reload()
        onGroupsChanged()
    }

    const openEdit = (member: GroupMember) => {
        setDialog({
            type: 'edit',
            target: member.kind === 'SELF' ? { type: 'self' } : { type: 'dependent', id: member.profileId },
        })
    }

    return (
        <div className="group-details">
            {backLink}

            {/* NAGŁÓWEK */}
            <section className="ui-card group-header">
                <div className="group-header-main">
                    <div className="group-card-icon large">
                        <Users size={24} />
                    </div>
                    <div>
                        <h2>{details.name}</h2>
                        <div className="group-card-meta">
                            <span className={`ui-badge ${isOwner ? 'solid' : 'green'}`}>
                                {isOwner && <Crown size={11} />}
                                {isOwner ? t('groups.details.youOwner') : t('groups.details.youMember')}
                            </span>
                            <span>
                                {t('groups.people', { count: details.members.length })}
                            </span>
                            <span>· {t('groups.details.since', { date: formatDate(details.createdAt) })}</span>
                        </div>
                    </div>
                </div>

                <div className="group-header-actions">
                    {isOwner && (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog({ type: 'rename' })}>
                            <Pencil size={15} />
                            {t('groups.details.rename')}
                        </button>
                    )}
                    <button type="button" className="ui-button-outline" onClick={() => setDialog({ type: 'leave' })}>
                        <LogOut size={15} />
                        {t('groups.details.leave')}
                    </button>
                    {isOwner && (
                        <button type="button" className="ui-button-danger soft" onClick={() => setDialog({ type: 'delete' })}>
                            <Trash2 size={15} />
                            {t('groups.details.delete')}
                        </button>
                    )}
                </div>
            </section>

            {message && (
                <div className="ui-alert success" role="status">
                    <CircleCheck size={17} />
                    <span>{message}</span>
                </div>
            )}

            {/* DODAWANIE OSÓB (kody zaproszeń wyłączone – nie ma dołączania do grup) */}
            {availableDependents.length > 0 && (
                <div className="group-tools">
                    {availableDependents.length > 0 && (
                        <AddDependentToGroup
                            groupId={details.id}
                            availableDependents={availableDependents}
                            onAdded={(updated) => refresh(t('groups.details.added', { count: updated.members.length }))}
                        />
                    )}
                </div>
            )}

            {/* CZŁONKOWIE */}
            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">{t('groups.details.membersEyebrow')}</span>
                    <h2>{t('groups.details.membersTitle')}</h2>
                    <p>{t('groups.details.membersHint')}</p>
                </div>
            </div>

            <GroupMembers
                members={details.members}
                myRole={details.myRole}
                byCode={byCode}
                onEdit={openEdit}
                onRemove={(member) => setDialog({ type: 'remove', member })}
            />

            {/* OKNA DIALOGOWE */}
            {dialog?.type === 'rename' && (
                <GroupForm
                    mode="rename"
                    groupId={details.id}
                    currentName={details.name}
                    onClose={() => setDialog(null)}
                    onSaved={() => {
                        setDialog(null)
                        refresh(t('groups.details.renamed'))
                    }}
                />
            )}

            {dialog?.type === 'delete' && (
                <ConfirmDialog
                    title={t('groups.details.deleteTitle', { name: details.name })}
                    confirmLabel={t('groups.details.delete')}
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await deleteGroup(details.id)
                        onGroupClosed(t('groups.details.deleted', { name: details.name }))
                    }}
                >
                    <p>
                        {t('groups.details.deleteText')}
                    </p>
                </ConfirmDialog>
            )}

            {dialog?.type === 'leave' && (
                <ConfirmDialog
                    title={t('groups.details.leaveTitle', { name: details.name })}
                    confirmLabel={t('groups.details.leave')}
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await leaveGroup(details.id)
                        onGroupClosed(t('groups.details.left', { name: details.name }))
                    }}
                >
                    {myDependentsInGroup.length > 0 && (
                        <p>
                            {t('groups.details.leaveDependents')}{' '}
                            <strong>{myDependentsInGroup.map((member) => member.displayName).join(', ')}</strong>.
                        </p>
                    )}
                    {isOwner && (
                        <p>
                            {t('groups.details.leaveOwner')}
                        </p>
                    )}
                    <p>{t('groups.details.leaveReturn')}</p>
                </ConfirmDialog>
            )}

            {dialog?.type === 'remove' && (
                <ConfirmDialog
                    title={t('groups.details.removeTitle', { name: dialog.member.displayName })}
                    confirmLabel={t('groups.members.remove')}
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await removeGroupMember(details.id, dialog.member.profileId)
                        refresh(t('groups.details.removed', { name: dialog.member.displayName }))
                    }}
                >
                    {dialog.member.kind === 'SELF' ? (
                        <p>
                            {t('groups.details.removeSelfText')}
                        </p>
                    ) : (
                        <p>{t('groups.details.removeDependentText')}</p>
                    )}
                </ConfirmDialog>
            )}

            {dialog?.type === 'edit' && me && (
                <ProfileForm
                    target={dialog.target}
                    hasHealthConsent={me.healthDataConsent}
                    onClose={() => setDialog(null)}
                    onConsentGiven={() => void refreshMe().catch(() => {})}
                    onSaved={(saved) => {
                        setDialog(null)
                        refresh(t('profilesTab.savedOther', { name: saved.displayName }))
                        dependents.reload()
                    }}
                />
            )}
        </div>
    )
}

export default GroupDetails
