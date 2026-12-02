import { useState } from 'react'
import { Eraser, Info, Pencil, UserPlus, Users } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { useAuth } from '../../auth/useAuth'
import { useLabels } from '../hooks/useLabels'
import { deleteDependent, fetchDependents, fetchOwnProfile, updateOwnProfile } from '../services/profilesService'
import type { Profile, ProfileTarget } from '../types/profile'
import { MAX_DEPENDENTS } from '../utils/profileUtils'
import ProfileCard from './ProfileCard'
import ProfileForm from './ProfileForm'
import { useTranslation } from 'react-i18next'

// Profil własny i/lub osoby bliskie (podopieczni – profile bez własnego konta).
// section: 'self' = zakładka Preferencje, 'dependents' = sekcja „Moje osoby” w zakładce Grupy.
type ProfilesTabProps = {
    section?: 'all' | 'self' | 'dependents'
}

function ProfilesTab({ section = 'all' }: ProfilesTabProps) {
    const { t } = useTranslation()
    const showSelf = section !== 'dependents'
    const showDependents = section !== 'self'
    const { me, refreshMe } = useAuth()
    const { byCode } = useLabels()

    const ownProfile = useApiData(me && showSelf ? `own-profile:${me.id}` : null, fetchOwnProfile)
    const dependents = useApiData(me && showDependents ? `dependents:${me.id}` : null, fetchDependents)

    const [editing, setEditing] = useState<ProfileTarget | null>(null)
    const [toDelete, setToDelete] = useState<Profile | null>(null)
    const [message, setMessage] = useState('')
    const [confirmClear, setConfirmClear] = useState(false)

    if (!me) return null

    const dependentList = dependents.data ?? []
    const limitReached = dependentList.length >= MAX_DEPENDENTS

    const refreshAll = async () => {
        if (showSelf) ownProfile.reload()
        if (showDependents) dependents.reload()
        try {
            await refreshMe()
        } catch {
            // błąd odświeżenia konta nie blokuje widoku – 401 obsługuje AuthProvider
        }
    }

    const handleSaved = (saved: Profile) => {
        setEditing(null)
        setMessage(saved.kind === 'SELF' ? t('profilesTab.savedSelf') : t('profilesTab.savedOther', { name: saved.displayName }))
        void refreshAll()
    }

    return (
        <div className="profiles-tab">
            {message && (
                <div className="ui-alert success" role="status">
                    <Info size={17} />
                    <span>{message}</span>
                    <button type="button" className="text-button profiles-dismiss" onClick={() => setMessage('')}>
                        {t('common.close')}
                    </button>
                </div>
            )}

            {showSelf && (
                <>
                    {/* PROFIL WŁASNY */}
                    <div className="ui-section-heading">
                        <div>
                            <span className="eyebrow">{t('profilesTab.eyebrowSelf')}</span>
                            <h2>{t('profilesTab.hello', { name: me.profile.displayName })}</h2>
                            <p>
                                {t('profilesTab.selfIntro')}
                            </p>
                        </div>
                    </div>

                    {ownProfile.loading && !ownProfile.data && <LoadingBox text={t('profilesTab.loadingSelf')} />}
                    {ownProfile.error && <ErrorBox error={ownProfile.error} onRetry={ownProfile.reload} />}
                    {ownProfile.data && (
                        <div className="profiles-self">
                            <ProfileCard
                                profile={ownProfile.data}
                                byCode={byCode}
                                onEdit={() => setEditing({ type: 'self' })}
                            />
                        </div>
                    )}
                    {ownProfile.data && section === 'self' && (
                        <div className="preferences-actions">
                            <button type="button" className="submit-button" onClick={() => setEditing({ type: 'self' })}>
                                <Pencil size={16} />
                                {t('profilesTab.editPrefs')}
                            </button>
                            <button
                                type="button"
                                className="discover-outline-button"
                                onClick={() => setConfirmClear(true)}
                            >
                                <Eraser size={16} />
                                {t('preferences.clear')}
                            </button>
                        </div>
                    )}
                </>
            )}

            {showDependents && (
                <>
            {/* OSOBY BLISKIE (podopieczni – bez własnego konta) */}
            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">{t('profilesTab.eyebrowPeople')}</span>
                    <h2>
                        {t('profilesTab.peopleTitle')}{' '}
                        <span className="profiles-count">
                            {dependentList.length}/{MAX_DEPENDENTS}
                        </span>
                    </h2>
                    <p>
                        {t('profilesTab.peopleIntro')}
                    </p>
                </div>

                {!limitReached && dependents.data && (
                    <button type="button" className="submit-button" onClick={() => setEditing({ type: 'newDependent' })}>
                        <UserPlus size={16} />
                        {t('profilesTab.addPerson')}
                    </button>
                )}
            </div>

            {limitReached && (
                <div className="ui-alert warning">
                    <Info size={17} />
                    {t('profilesTab.limit', { max: MAX_DEPENDENTS })}
                </div>
            )}

            {dependents.loading && !dependents.data && <LoadingBox text={t('profilesTab.loadingPeople')} />}
            {dependents.error && <ErrorBox error={dependents.error} onRetry={dependents.reload} />}

            {dependents.data && dependentList.length === 0 && (
                <div className="ui-empty">
                    <div className="empty-icon">
                        <Users size={24} />
                    </div>
                    <h3>{t('profilesTab.emptyTitle')}</h3>
                    <p>
                        {t('profilesTab.emptyText')}
                    </p>
                </div>
            )}

            {dependentList.length > 0 && (
                <div className="profiles-grid">
                    {dependentList.map((dependent) => (
                        <ProfileCard
                            key={dependent.id}
                            profile={dependent}
                            byCode={byCode}
                            onEdit={() => setEditing({ type: 'dependent', id: dependent.id })}
                            onDelete={() => setToDelete(dependent)}
                        />
                    ))}
                </div>
            )}
                </>
            )}

            {editing && (
                <ProfileForm
                    target={editing}
                    hasHealthConsent={me.healthDataConsent}
                    onSaved={handleSaved}
                    onConsentGiven={() => void refreshMe().catch(() => {})}
                    onClose={() => setEditing(null)}
                />
            )}

            {confirmClear && ownProfile.data && (
                <ConfirmDialog
                    title={t('profilesTab.clearTitle')}
                    confirmLabel={t('preferences.clearConfirm')}
                    onClose={() => setConfirmClear(false)}
                    onConfirm={async () => {
                        const current = ownProfile.data!
                        // Pełna zamiana profilu: czyścimy kryteria, zostawiamy imię, rok urodzenia i notatkę
                        await updateOwnProfile({
                            displayName: current.displayName,
                            birthYear: current.birthYear,
                            maxBudget: null,
                            languages: [],
                            labels: [],
                            note: current.note,
                            needsVisibleToGroups: current.needsVisibleToGroups ?? false,
                        })
                        setMessage(t('profilesTab.cleared'))
                        await refreshAll()
                    }}
                >
                    <p>{t('profilesTab.clearText1')}</p>
                    <p>{t('profilesTab.clearText2')}</p>
                </ConfirmDialog>
            )}

            {toDelete && (
                <ConfirmDialog
                    title={t('profilesTab.deleteTitle', { name: toDelete.displayName })}
                    confirmLabel={t('profiles.delete')}
                    onClose={() => setToDelete(null)}
                    onConfirm={async () => {
                        await deleteDependent(toDelete.id)
                        setMessage(t('profilesTab.deleted', { name: toDelete.displayName }))
                        dependents.reload()
                    }}
                >
                    <p>
                        {t('profilesTab.deleteText1')}
                    </p>
                    <p>
                        <strong>{toDelete.displayName}</strong> {t('profilesTab.deleteText2')}
                    </p>
                </ConfirmDialog>
            )}
        </div>
    )
}

export default ProfilesTab
