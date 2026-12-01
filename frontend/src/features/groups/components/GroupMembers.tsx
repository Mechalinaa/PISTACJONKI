import { Crown, EyeOff, Languages, Pencil, UserMinus, Wallet } from 'lucide-react'

import LabelList from '../../profiles/components/LabelList'
import type { Label } from '../../profiles/types/profile'
import { RELATION_LABELS, describeAge, describeBudget, getLanguageName } from '../../profiles/utils/profileUtils'
import type { GroupMember, GroupRole } from '../types/group'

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
    const isMyself = member.mine && member.kind === 'SELF'
    const isLimited = member.visibility === 'LIMITED'

    let kindLabel = 'Użytkownik'
    if (member.kind === 'DEPENDENT') {
        kindLabel = member.relation ? `Podopieczny · ${RELATION_LABELS[member.relation]}` : 'Podopieczny'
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
                        {isMyself && <span className="member-you">(Ty)</span>}
                    </h4>
                    <div className="member-badges">
                        {member.role === 'OWNER' && (
                            <span className="ui-badge solid">
                                <Crown size={11} />
                                Właściciel
                            </span>
                        )}
                        <span className="ui-badge">{kindLabel}</span>
                        {member.mine && member.kind === 'DEPENDENT' && (
                            <span className="ui-badge green">Twój podopieczny</span>
                        )}
                    </div>
                </div>

                <div className="profile-card-actions">
                    {member.mine && (
                        <button
                            type="button"
                            className="ui-icon-button"
                            onClick={onEdit}
                            aria-label={`Edytuj profil ${member.displayName}`}
                            title="Edytuj profil"
                        >
                            <Pencil size={16} />
                        </button>
                    )}
                    {canRemove && (
                        <button
                            type="button"
                            className="ui-icon-button danger"
                            onClick={onRemove}
                            aria-label={`Usuń ${member.displayName} z grupy`}
                            title="Usuń z grupy"
                        >
                            <UserMinus size={16} />
                        </button>
                    )}
                </div>
            </header>

            <ul className="profile-facts">
                <li>{describeAge(member.age)}</li>
                {member.kind === 'DEPENDENT' && guardianName && <li>Opiekun: {guardianName}</li>}
                <li>
                    <Languages size={14} />
                    {member.languages.length > 0
                        ? member.languages.map(getLanguageName).join(', ')
                        : 'Języki: nie podano'}
                </li>
                {/* Budżet: przy LIMITED backend zawsze zwraca null – nie zgadujemy */}
                <li>
                    <Wallet size={14} />
                    {isLimited ? 'Budżet: nieudostępniony' : describeBudget(member.maxBudget)}
                </li>
            </ul>

            <div className="profile-card-labels">
                <span className="profile-card-label-title">Zainteresowania</span>
                <LabelList codes={member.interests} byCode={byCode} emptyText="Brak udostępnionych zainteresowań." />
            </div>

            {member.preferences.length > 0 && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">Preferencje</span>
                    <LabelList codes={member.preferences} byCode={byCode} />
                </div>
            )}

            <div className="profile-card-labels">
                <span className="profile-card-label-title">Potrzeby i ograniczenia</span>
                {member.needsHidden || member.needs === null ? (
                    <p className="member-hidden">
                        <EyeOff size={14} />
                        Brak udostępnionych informacji. To nie znaczy, że ta osoba nie ma potrzeb – przy
                        planowaniu i tak je uwzględnimy.
                    </p>
                ) : (
                    <LabelList codes={member.needs} byCode={byCode} emptyText="Brak zgłoszonych potrzeb." />
                )}
            </div>

            {/* Notatka: przy LIMITED zawsze null; przy FULL pokazujemy, jeśli jest */}
            {!isLimited && member.note && <p className="profile-note">„{member.note}”</p>}
        </li>
    )
}

export default GroupMembers
