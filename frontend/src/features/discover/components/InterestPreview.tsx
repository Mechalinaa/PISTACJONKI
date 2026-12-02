import { Pencil } from 'lucide-react'

import type { CombinedProfile } from '../../profiles/types/profile'
import type { SearchProfileOption } from '../types/event'
import { useTranslation } from 'react-i18next'

type InterestPreviewProps = {
    profile: CombinedProfile | null // profil połączony z POST /api/profiles/combined; null = gość albo wczytywanie
    type: SearchProfileOption['type'] | null
    loading: boolean
    failed: boolean // nie udało się wczytać profilu
    isGuest: boolean
    onEditProfile: () => void
}

// Podgląd danych, z których korzysta tryb „Dopasuj do mnie”: zainteresowania (warunek konieczny),
// preferencje (kolejność) i potrzeby (sprawdzane, gdy dane wydarzenia na to pozwalają).
// Tylko do podglądu – edycja w profilu.
function InterestPreview({ profile, type, loading, failed, isGuest, onEditProfile }: InterestPreviewProps) {
    const { t } = useTranslation()
    if (isGuest) {
        return (
            <div className="discover-interests">
                <div className="discover-interests-heading">
                    <div>
                        <strong>{t('interests.yours')}</strong>
                        <span>{t('interests.guestHint')}</span>
                    </div>
                </div>
            </div>
        )
    }

    const isGroup = type === 'group'
    let subtitle = t('interests.fromYourProfile')
    if (profile && isGroup) {
        subtitle = t('interests.combining', { names: profile.members.map((member) => member.displayName).join(', ') })
    } else if (profile && type === 'dependent') {
        subtitle = t('interests.fromProfile', { names: profile.members.map((member) => member.displayName).join(', ') })
    }

    const needs = profile ? profile.needs.map((need) => need.name) : []

    return (
        <div className="discover-interests">
            <div className="discover-interests-heading">
                <div>
                    <strong>{isGroup ? t('interests.group') : t('interests.title')}</strong>
                    <span>{subtitle}</span>
                </div>

                <button type="button" className="text-button" onClick={onEditProfile}>
                    <Pencil size={14} />
                    {t('interests.editProfile')}
                </button>
            </div>

            {loading && <p className="discover-muted">{t('interests.loading')}</p>}

            {!loading && failed && <p className="discover-muted">{t('interests.failed')}</p>}

            {!loading && !failed && profile && profile.interests.all.length === 0 && (
                <p className="discover-muted">
                    {t('interests.empty')}
                </p>
            )}

            {!loading && profile && profile.interests.all.length > 0 && (
                <div className="discover-chips">
                    {profile.interests.all.map((interest) => (
                        <span key={interest.code} className="discover-chip">
                            {interest.name}
                            {isGroup && ` · ${t('interests.peopleShort', { count: interest.count })}`}
                        </span>
                    ))}
                </div>
            )}

            {!loading && profile && profile.preferences.length > 0 && (
                <p className="discover-muted">
                    {t('interests.preferences', { list: profile.preferences.map((p) => p.name).join(', ') })}
                </p>
            )}

            {!loading && needs.length > 0 && <p className="discover-muted">{t('interests.needs', { list: needs.join(', ') })}</p>}
        </div>
    )
}

export default InterestPreview
