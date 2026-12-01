import { useState } from 'react'
import { Info, UserPlus, Users } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../../../components/LoadState'
import { useApiData } from '../../../hooks/useApiData'
import { useAuth } from '../../auth/useAuth'
import { useLabels } from '../hooks/useLabels'
import { deleteDependent, fetchDependents, fetchOwnProfile } from '../services/profilesService'
import type { Profile, ProfileTarget } from '../types/profile'
import { MAX_DEPENDENTS } from '../utils/profileUtils'
import AccountPanel from './AccountPanel'
import ProfileCard from './ProfileCard'
import ProfileForm from './ProfileForm'

// Zakładka „Moje profile”: konto, profil własny i podopieczni
function ProfilesTab() {
    const { me, logout, refreshMe } = useAuth()
    const { byCode } = useLabels()

    const ownProfile = useApiData(me ? `own-profile:${me.id}` : null, fetchOwnProfile)
    const dependents = useApiData(me ? `dependents:${me.id}` : null, fetchDependents)

    const [editing, setEditing] = useState<ProfileTarget | null>(null)
    const [toDelete, setToDelete] = useState<Profile | null>(null)
    const [message, setMessage] = useState('')

    if (!me) return null

    const dependentList = dependents.data ?? []
    const limitReached = dependentList.length >= MAX_DEPENDENTS

    const refreshAll = async () => {
        ownProfile.reload()
        dependents.reload()
        try {
            await refreshMe()
        } catch {
            // błąd odświeżenia konta nie blokuje widoku – 401 obsługuje AuthProvider
        }
    }

    const handleSaved = (saved: Profile) => {
        setEditing(null)
        setMessage(saved.kind === 'SELF' ? 'Zapisano Twój profil.' : `Zapisano profil: ${saved.displayName}.`)
        void refreshAll()
    }

    return (
        <div className="profiles-tab">
            <AccountPanel
                me={me}
                onLogout={logout}
                onConsentChanged={refreshAll}
                onAccountDeleted={logout}
            />

            {message && (
                <div className="ui-alert success" role="status">
                    <Info size={17} />
                    <span>{message}</span>
                    <button type="button" className="text-button profiles-dismiss" onClick={() => setMessage('')}>
                        Zamknij
                    </button>
                </div>
            )}

            {/* PROFIL WŁASNY */}
            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">TWÓJ PROFIL</span>
                    <h2>Co lubisz i czego potrzebujesz?</h2>
                    <p>Na tej podstawie Odkrywaj dobiera wydarzenia.</p>
                </div>
            </div>

            {ownProfile.loading && !ownProfile.data && <LoadingBox text="Wczytuję Twój profil…" />}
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

            {/* PODOPIECZNI */}
            <div className="ui-section-heading">
                <div>
                    <span className="eyebrow">PODOPIECZNI</span>
                    <h2>
                        Profile bliskich{' '}
                        <span className="profiles-count">
                            {dependentList.length}/{MAX_DEPENDENTS}
                        </span>
                    </h2>
                    <p>Osoby bez własnego konta, np. dziecko albo starszy rodzic. Edytujesz je tylko Ty.</p>
                </div>

                {!limitReached && dependents.data && (
                    <button type="button" className="submit-button" onClick={() => setEditing({ type: 'newDependent' })}>
                        <UserPlus size={16} />
                        Dodaj podopiecznego
                    </button>
                )}
            </div>

            {limitReached && (
                <div className="ui-alert warning">
                    <Info size={17} />
                    Masz już {MAX_DEPENDENTS} podopiecznych – to maksymalna liczba. Usuń któryś profil, aby dodać
                    nowy.
                </div>
            )}

            {dependents.loading && !dependents.data && <LoadingBox text="Wczytuję podopiecznych…" />}
            {dependents.error && <ErrorBox error={dependents.error} onRetry={dependents.reload} />}

            {dependents.data && dependentList.length === 0 && (
                <div className="ui-empty">
                    <div className="empty-icon">
                        <Users size={24} />
                    </div>
                    <h3>Nie masz jeszcze podopiecznych</h3>
                    <p>
                        Dodaj profil dziecka, rodzica lub innej bliskiej osoby, żeby planować wspólne wyjścia z
                        uwzględnieniem ich potrzeb.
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

            {editing && (
                <ProfileForm
                    target={editing}
                    hasHealthConsent={me.healthDataConsent}
                    onSaved={handleSaved}
                    onConsentGiven={() => void refreshMe().catch(() => {})}
                    onClose={() => setEditing(null)}
                />
            )}

            {toDelete && (
                <ConfirmDialog
                    title={`Usunąć profil ${toDelete.displayName}?`}
                    confirmLabel="Usuń profil"
                    onClose={() => setToDelete(null)}
                    onConfirm={async () => {
                        await deleteDependent(toDelete.id)
                        setMessage(`Usunięto profil: ${toDelete.displayName}.`)
                        dependents.reload()
                    }}
                >
                    <p>
                        Profil zostanie usunięty na zawsze – razem z zainteresowaniami i potrzebami tej osoby.
                    </p>
                    <p>
                        <strong>{toDelete.displayName}</strong> zniknie też ze wszystkich grup, do których
                        należy.
                    </p>
                </ConfirmDialog>
            )}
        </div>
    )
}

export default ProfilesTab
