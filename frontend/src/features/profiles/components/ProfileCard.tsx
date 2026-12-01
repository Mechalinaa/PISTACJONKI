import { Eye, EyeOff, Pencil, Trash2 } from 'lucide-react'

import type { Label, Profile } from '../types/profile'
import { describeAge, describeProfileKind, getLanguageName } from '../utils/profileUtils'
import LabelList from './LabelList'

type ProfileCardProps = {
    profile: Profile
    byCode: Map<string, Label>
    onEdit: () => void
    onDelete?: () => void // tylko podopieczni
}

// Karta profilu: własnego (wyróżniona) albo podopiecznego.
// Jeden przycisk edycji w nagłówku karty.
function ProfileCard({ profile, byCode, onEdit, onDelete }: ProfileCardProps) {
    const isSelf = profile.kind === 'SELF'
    const hasType = (type: Label['type']) => profile.labels.some((code) => byCode.get(code)?.type === type)
    const hasNeeds = hasType('NEED')

    const facts = [
        describeAge(profile.age),
        profile.languages.length > 0
            ? profile.languages.map(getLanguageName).join(', ')
            : 'Języki: nie podano',
    ]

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
                    <button
                        type="button"
                        className="ui-button-outline profile-edit-button"
                        onClick={onEdit}
                        aria-label={`Edytuj profil ${profile.displayName}`}
                    >
                        <Pencil size={14} />
                        Edytuj
                    </button>
                    {onDelete && (
                        <button
                            type="button"
                            className="ui-icon-button danger"
                            onClick={onDelete}
                            aria-label={`Usuń profil ${profile.displayName}`}
                            title="Usuń profil"
                        >
                            <Trash2 size={17} />
                        </button>
                    )}
                </div>
            </header>

            <p className="profile-facts-line">{facts.join(' · ')}</p>

            <div className="profile-card-labels">
                <span className="profile-card-label-title">Zainteresowania</span>
                <LabelList
                    codes={profile.labels}
                    byCode={byCode}
                    type="INTEREST"
                    limit={8}
                    emptyText="Nie wybrano jeszcze zainteresowań."
                />
            </div>

            {hasType('PREFERENCE') && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">Preferencje</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="PREFERENCE" limit={5} />
                </div>
            )}

            {hasNeeds && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">Potrzeby i dostępność</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="NEED" limit={5} />
                </div>
            )}

            {/* Informacja dla członków grup – tylko u podopiecznych */}
            {!isSelf && profile.note && <p className="profile-note">„{profile.note}”</p>}

            {isSelf && hasNeeds && (
                <p className="profile-visibility">
                    {profile.needsVisibleToGroups ? <Eye size={14} /> : <EyeOff size={14} />}
                    {profile.needsVisibleToGroups
                        ? 'Twoje potrzeby widzą członkowie Twoich grup'
                        : 'Twoje potrzeby są ukryte przed grupami'}
                </p>
            )}
        </article>
    )
}

export default ProfileCard
