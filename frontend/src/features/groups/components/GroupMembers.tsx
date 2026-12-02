import { Crown, EyeOff, Languages, Pencil, UserMinus } from 'lucide-react'

import LabelList from '../../profiles/components/LabelList'
import type { Label } from '../../profiles/types/profile'
import { relationLabel, describeAge, getLanguageName } from '../../profiles/utils/profileUtils'
import type { GroupMember, GroupRole } from '../types/group'
import { useTranslation } from 'react-i18next'

type GroupMembersProps = {
    members: GroupMember[]
    myRole: GroupRole
    byCode: Map<string, Label>
    onEdit: (member: GroupMember) => void
    onRemove: (member: GroupMember) => void
}

// Czy mogę usunąć tego członka? (backend i tak to sprawdza)
// Właściciel – każdego oprócz siebie (siebie usuwa się przez „Opuść grupę”);
// opiekun – swojego podopiecznego.
function canRemove(member: GroupMember, myRole: GroupRole): boolean {
    const isMyself = member.mine && member.kind === 'SELF'
    if (isMyself) return false
    if (myRole === 'OWNER') return true
    return member.mine && member.kind === 'DEPENDENT'
}

// Lista członków grupy z zachowaniem zasad widoczności (PROFILES_API.md, sekcja 7)
function GroupMembers({ members, myRole, byCode, onEdit, onRemove }: GroupMembersProps) {
    const nameOf = (profileId: string | null) =>
        members.find((member) => member.profileId === profileId)?.displayName ?? null

    return (
        <ul className="group-members">
            {members.map((member) => (
                <MemberCard
                    key={member.profileId}
                    member={member}
                    guardianName={nameOf(member.guardianProfileId)}
                    byCode={byCode}
                    canRemove={canRemove(member, myRole)}
                    onEdit={() => onEdit(member)}
                    onRemove={() => onRemove(member)}
                />
            ))}
        </ul>
    )
}

type MemberCardProps = {
    member: GroupMember
    guardianName: string | null
    byCode: Map<string, Label>
    canRemove: boolean
    onEdit: () => void
    onRemove: () => void
}

function MemberCard({ member, guardianName, byCode, canRemove, onEdit, onRemove }: MemberCardProps) {
    const { t } = useTranslation()
    const isMyself = member.mine && member.kind === 'SELF'
    const isLimited = member.visibility === 'LIMITED'

    let kindLabel = t('groups.members.user')
    if (member.kind === 'DEPENDENT') {
        kindLabel = member.relation
            ? t('groups.members.closePersonWithRelation', { relation: relationLabel(member.relation) })
            : t('groups.members.closePerson')
    }

    return (
        <li className={`member-card ${isMyself ? 'me' : ''}`}>
            <header className="member-header">
                <div className={`profile-avatar ${isMyself ? 'self' : ''}`} aria-hidden="true">
                    {member.displayName.charAt(0).toUpperCase()}
                </div>

                <div className="member-title">
                    <h4>
                        {member.displayName}
                        {isMyself && <span className="member-you">{t('groups.members.you')}</span>}
                    </h4>
                    <div className="member-badges">
                        {member.role === 'OWNER' && (
                            <span className="ui-badge solid">
                                <Crown size={11} />
                                {t('groups.owner')}
                            </span>
                        )}
                        <span className="ui-badge">{kindLabel}</span>
                        {member.mine && member.kind === 'DEPENDENT' && (
                            <span className="ui-badge green">{t('groups.members.yourPerson')}</span>
                        )}
                    </div>
                </div>

                <div className="profile-card-actions">
                    {member.mine && (
                        <button
                            type="button"
                            className="ui-icon-button"
                            onClick={onEdit}
                            aria-label={t('profiles.editAria', { name: member.displayName })}
                            title={t('interests.editProfile')}
                        >
                            <Pencil size={16} />
                        </button>
                    )}
                    {canRemove && (
                        <button
                            type="button"
                            className="ui-icon-button danger"
                            onClick={onRemove}
                            aria-label={t('groups.members.removeAria', { name: member.displayName })}
                            title={t('groups.members.remove')}
                        >
                            <UserMinus size={16} />
                        </button>
                    )}
                </div>
            </header>

            <ul className="profile-facts">
                <li>{describeAge(member.age)}</li>
                {member.kind === 'DEPENDENT' && guardianName && <li>{t('groups.members.guardian', { name: guardianName })}</li>}
                <li>
                    <Languages size={14} />
                    {member.languages.length > 0
                        ? member.languages.map(getLanguageName).join(', ')
                        : t('profiles.languagesUnknown')}
                </li>
            </ul>

            <div className="profile-card-labels">
                <span className="profile-card-label-title">{t('interests.title')}</span>
                <LabelList codes={member.interests} byCode={byCode} emptyText={t('groups.members.noInterests')} />
            </div>

            {member.preferences.length > 0 && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">{t('pages.preferences')}</span>
                    <LabelList codes={member.preferences} byCode={byCode} />
                </div>
            )}

            <div className="profile-card-labels">
                <span className="profile-card-label-title">{t('groups.members.needs')}</span>
                {member.needsHidden || member.needs === null ? (
                    <p className="member-hidden">
                        <EyeOff size={14} />
                        {t('groups.members.needsHidden')}
                    </p>
                ) : (
                    <LabelList codes={member.needs} byCode={byCode} emptyText={t('groups.members.noNeeds')} />
                )}
            </div>

            {/* Informacja dla grupy – tylko u podopiecznych (przy LIMITED backend i tak zwraca null) */}
            {!isLimited && member.kind === 'DEPENDENT' && member.note && (
                <p className="profile-note">„{member.note}”</p>
            )}
        </li>
    )
}

export default GroupMembers
