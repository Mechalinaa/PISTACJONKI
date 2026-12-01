import { Eye, EyeOff, Languages, Pencil, Trash2, Wallet } from 'lucide-react'

import type { Label, Profile } from '../types/profile'
import { describeAge, describeBudget, describeProfileKind, getLanguageName } from '../utils/profileUtils'
import LabelList from './LabelList'

type ProfileCardProps = {
    profile: Profile
    byCode: Map<string, Label>
    onEdit: () => void
    onDelete?: () => void // tylko podopieczni
}

// Karta profilu: własnego (wyróżniona) albo podopiecznego.
// Pokazuje wyłącznie pola udostępniane przez API.
function ProfileCard({ profile, byCode, onEdit, onDelete }: ProfileCardProps) {
    const isSelf = profile.kind === 'SELF'

    return (
        <article className={`profile-card ${isSelf ? 'self' : 'dependent'}`}>
            <header className="profile-card-header">
                <div className={`profile-avatar ${isSelf ? 'self' : ''}`} aria-hidden="true">
                    {profile.displayName.charAt(0).toUpperCase()}
                </div>

                <div className="profile-card-title">
                    <h3>{profile.displayName}</h3>
                    <span className={`ui-badge ${isSelf ? 'solid' : 'green'}`}>{describeProfileKind(profile)}</span>
                </div>

                <div className="profile-card-actions">
                    <button type="button" className="ui-icon-button" onClick={onEdit} aria-label={`Edytuj profil ${profile.displayName}`} title="Edytuj">
                        <Pencil size={17} />
                    </button>
                    {onDelete && (
                        <button
                            type="button"
                            className="ui-icon-button danger"
                            onClick={onDelete}
                            aria-label={`Usuń profil ${profile.displayName}`}
                            title="Usuń"
                        >
                            <Trash2 size={17} />
                        </button>
                    )}
                </div>
            </header>

            <ul className="profile-facts">
                <li>{describeAge(profile.age)}</li>
                <li>
                    <Wallet size={14} />
                    {describeBudget(profile.maxBudget)}
                </li>
                <li>
                    <Languages size={14} />
                    {profile.languages.length > 0
                        ? profile.languages.map(getLanguageName).join(', ')
                        : 'Języki: nie podano'}
                </li>
            </ul>

            <div className="profile-card-labels">
                <span className="profile-card-label-title">Zainteresowania</span>
                <LabelList codes={profile.labels} byCode={byCode} type="INTEREST" limit={6} emptyText="Brak wybranych zainteresowań." />
            </div>

            {profile.labels.some((code) => byCode.get(code)?.type === 'PREFERENCE') && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">Preferencje</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="PREFERENCE" limit={4} />
                </div>
            )}

            {profile.labels.some((code) => byCode.get(code)?.type === 'NEED') && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">Potrzeby</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="NEED" limit={4} />
                </div>
            )}

            {profile.note && <p className="profile-note">„{profile.note}”</p>}

            {isSelf && (
                <p className="profile-visibility">
                    {profile.needsVisibleToGroups ? <Eye size={14} /> : <EyeOff size={14} />}
                    {profile.needsVisibleToGroups
                        ? 'Twoje potrzeby widzą członkowie Twoich grup'
                        : 'Twoje potrzeby są ukryte przed grupami'}
                </p>
            )}

            <button type="button" className="profile-card-edit" onClick={onEdit}>
                <Pencil size={14} />
                Edytuj
            </button>
        </article>
    )
}

export default ProfileCard
