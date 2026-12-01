import { useCallback, useState } from 'react'
import { ArrowLeft, CircleCheck, Crown, LogOut, Pencil, Trash2, Users } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { formatDate, pluralize } from '../../../utils/format'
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
import InviteCode from './InviteCode'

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
            Wszystkie grupy
        </button>
    )

    if (group.loading && !details) {
        return (
            <div>
                {backLink}
                <LoadingBox text="Wczytuję grupę…" />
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
                                {isOwner ? 'Jesteś właścicielem' : 'Jesteś członkiem'}
                            </span>
                            <span>
                                {details.members.length}{' '}
                                {pluralize(details.members.length, 'osoba', 'osoby', 'osób')}
                            </span>
                            <span>· od {formatDate(details.createdAt)}</span>
                        </div>
                    </div>
                </div>

                <div className="group-header-actions">
                    {isOwner && (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog({ type: 'rename' })}>
                            <Pencil size={15} />
                            Zmień nazwę
                        </button>
                    )}
                    <button type="button" className="ui-button-outline" onClick={() => setDialog({ type: 'leave' })}>
                        <LogOut size={15} />
                        Opuść grupę
                    </button>
                    {isOwner && (
                        <button type="button" className="ui-button-danger soft" onClick={() => setDialog({ type: 'delete' })}>
                            <Trash2 size={15} />
                            Usuń grupę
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

            {/* ZAPROSZENIA I PODOPIECZNI */}
            {(isOwner || availableDependents.length > 0) && (
                <div className="group-tools">
                    {isOwner && <InviteCode groupId={details.id} invite={details.invite} onGenerated={group.reload} />}
                    {availableDependents.length > 0 && (
                        <AddDependentToGroup
                            groupId={details.id}
                            availableDependents={availableDependents}
                            onAdded={(updated) => refresh(`Dodano do grupy. Członków: ${updated.members.length}.`)}
                        />
                    )}
                </div>
            )}

            {/* CZŁONKOWIE */}
            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">CZŁONKOWIE</span>
                    <h2>Kto należy do grupy?</h2>
                    <p>Widzisz tylko to, co poszczególne osoby udostępniają grupie.</p>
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
                        refresh('Zmieniono nazwę grupy.')
                    }}
                />
            )}

            {dialog?.type === 'delete' && (
                <ConfirmDialog
                    title={`Usunąć grupę „${details.name}”?`}
                    confirmLabel="Usuń grupę"
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await deleteGroup(details.id)
                        onGroupClosed(`Usunięto grupę „${details.name}”.`)
                    }}
                >
                    <p>
                        Grupa zniknie dla wszystkich członków. Profile osób i podopiecznych zostaną – usuwamy tylko
                        samą grupę.
                    </p>
                </ConfirmDialog>
            )}

            {dialog?.type === 'leave' && (
                <ConfirmDialog
                    title={`Opuścić grupę „${details.name}”?`}
                    confirmLabel="Opuść grupę"
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await leaveGroup(details.id)
                        onGroupClosed(`Opuszczono grupę „${details.name}”.`)
                    }}
                >
                    {myDependentsInGroup.length > 0 && (
                        <p>
                            Razem z Tobą grupę opuszczą Twoi podopieczni:{' '}
                            <strong>{myDependentsInGroup.map((member) => member.displayName).join(', ')}</strong>.
                        </p>
                    )}
                    {isOwner && (
                        <p>
                            Jesteś właścicielem – grupę przejmie najdłużej obecny inny użytkownik. Jeśli nie ma
                            innych użytkowników, grupa zostanie usunięta.
                        </p>
                    )}
                    <p>Aby wrócić, potrzebny będzie nowy kod zaproszenia.</p>
                </ConfirmDialog>
            )}

            {dialog?.type === 'remove' && (
                <ConfirmDialog
                    title={`Usunąć z grupy: ${dialog.member.displayName}?`}
                    confirmLabel="Usuń z grupy"
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await removeGroupMember(details.id, dialog.member.profileId)
                        refresh(`Usunięto z grupy: ${dialog.member.displayName}.`)
                    }}
                >
                    {dialog.member.kind === 'SELF' ? (
                        <p>
                            Ta osoba straci dostęp do grupy, a razem z nią z grupy znikną jej podopieczni. Wrócić
                            może tylko z nowym kodem zaproszenia.
                        </p>
                    ) : (
                        <p>Profil podopiecznego nie zostanie usunięty – zniknie tylko z tej grupy.</p>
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
                        refresh(`Zapisano profil: ${saved.displayName}.`)
                        dependents.reload()
                    }}
                />
            )}
        </div>
    )
}

export default GroupDetails
