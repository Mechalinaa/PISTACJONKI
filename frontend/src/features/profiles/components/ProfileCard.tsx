import { Eye, EyeOff, Pencil, Trash2 } from 'lucide-react'

import type { Label, Profile } from '../types/profile'
import { describeAge, describeProfileKind, getLanguageName } from '../utils/profileUtils'
import LabelList from './LabelList'
import { useTranslation } from 'react-i18next'

type ProfileCardProps = {
    profile: Profile
    byCode: Map<string, Label>
    onEdit: () => void
    onDelete?: () => void // tylko podopieczni
}

// Karta profilu: własnego (wyróżniona) albo podopiecznego.
// Jeden przycisk edycji w nagłówku karty.
function ProfileCard({ profile, byCode, onEdit, onDelete }: ProfileCardProps) {
    const { t } = useTranslation()
    const isSelf = profile.kind === 'SELF'
    const hasType = (type: Label['type']) => profile.labels.some((code) => byCode.get(code)?.type === type)
    const hasNeeds = hasType('NEED')

    const facts = [
        describeAge(profile.age),
        profile.languages.length > 0
            ? profile.languages.map(getLanguageName).join(', ')
            : t('profiles.languagesUnknown'),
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
                        aria-label={t('profiles.editAria', { name: profile.displayName })}
                    >
                        <Pencil size={14} />
                        {t('common.edit')}
                    </button>
                    {onDelete && (
                        <button
                            type="button"
                            className="ui-icon-button danger"
                            onClick={onDelete}
                            aria-label={t('profiles.deleteAria', { name: profile.displayName })}
                            title={t('profiles.delete')}
                        >
                            <Trash2 size={17} />
                        </button>
                    )}
                </div>
            </header>

            <p className="profile-facts-line">{facts.join(' · ')}</p>

            <div className="profile-card-labels">
                <span className="profile-card-label-title">{t('interests.title')}</span>
                <LabelList
                    codes={profile.labels}
                    byCode={byCode}
                    type="INTEREST"
                    limit={8}
                    emptyText={t('profiles.noInterests')}
                />
            </div>

            {hasType('PREFERENCE') && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">{t('pages.preferences')}</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="PREFERENCE" limit={5} />
                </div>
            )}

            {hasNeeds && (
                <div className="profile-card-labels">
                    <span className="profile-card-label-title">{t('profiles.needsTitle')}</span>
                    <LabelList codes={profile.labels} byCode={byCode} type="NEED" limit={5} />
                </div>
            )}

            {/* Informacja dla członków grup – tylko u podopiecznych */}
            {!isSelf && profile.note && <p className="profile-note">„{profile.note}”</p>}

            {isSelf && hasNeeds && (
                <p className="profile-visibility">
                    {profile.needsVisibleToGroups ? <Eye size={14} /> : <EyeOff size={14} />}
                    {profile.needsVisibleToGroups
                        ? t('profiles.needsVisible')
                        : t('profiles.needsHidden')}
                </p>
            )}
        </article>
    )
}

export default ProfileCard
