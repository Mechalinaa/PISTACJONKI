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

// Profil własny i/lub osoby bliskie (podopieczni – profile bez własnego konta).
// section: 'self' = zakładka Preferencje, 'dependents' = sekcja „Moje osoby” w zakładce Grupy.
type ProfilesTabProps = {
    section?: 'all' | 'self' | 'dependents'
}

function ProfilesTab({ section = 'all' }: ProfilesTabProps) {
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
        setMessage(saved.kind === 'SELF' ? 'Zapisano Twój profil.' : `Zapisano profil: ${saved.displayName}.`)
        void refreshAll()
    }

    return (
        <div className="profiles-tab">
            {message && (
                <div className="ui-alert success" role="status">
                    <Info size={17} />
                    <span>{message}</span>
                    <button type="button" className="text-button profiles-dismiss" onClick={() => setMessage('')}>
                        Zamknij
                    </button>
                </div>
            )}

            {showSelf && (
                <>
                    {/* PROFIL WŁASNY */}
                    <div className="ui-section-heading">
                        <div>
                            <span className="eyebrow">TWOJE PREFERENCJE</span>
                            <h2>Cześć, {me.profile.displayName}!</h2>
                            <p>
                                Twoje zainteresowania, potrzeby, budżet i języki – na ich podstawie Odkrywaj dobiera
                                wydarzenia.
                            </p>
                        </div>
                    </div>

                    {ownProfile.loading && !ownProfile.data && <LoadingBox text="Wczytuję Twoje preferencje…" />}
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
                                Edytuj preferencje
                            </button>
                            <button
                                type="button"
                                className="discover-outline-button"
                                onClick={() => setConfirmClear(true)}
                            >
                                <Eraser size={16} />
                                Wyczyść preferencje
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
                    <span className="eyebrow">MOJE OSOBY</span>
                    <h2>
                        Osoby, z którymi chodzisz na wydarzenia{' '}
                        <span className="profiles-count">
                            {dependentList.length}/{MAX_DEPENDENTS}
                        </span>
                    </h2>
                    <p>
                        Partner, dziecko, rodzic, znajomi – osoby bez konta w aplikacji. Każda ma własne
                        zainteresowania. Edytujesz je tylko Ty.
                    </p>
                </div>

                {!limitReached && dependents.data && (
                    <button type="button" className="submit-button" onClick={() => setEditing({ type: 'newDependent' })}>
                        <UserPlus size={16} />
                        Dodaj osobę
                    </button>
                )}
            </div>

            {limitReached && (
                <div className="ui-alert warning">
                    <Info size={17} />
                    Masz już {MAX_DEPENDENTS} osób – to maksymalna liczba. Usuń któryś profil, aby dodać
                    nowy.
                </div>
            )}

            {dependents.loading && !dependents.data && <LoadingBox text="Wczytuję osoby…" />}
            {dependents.error && <ErrorBox error={dependents.error} onRetry={dependents.reload} />}

            {dependents.data && dependentList.length === 0 && (
                <div className="ui-empty">
                    <div className="empty-icon">
                        <Users size={24} />
                    </div>
                    <h3>Nie masz jeszcze dodanych osób</h3>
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
                    title="Wyczyścić preferencje?"
                    confirmLabel="Wyczyść"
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
                        setMessage('Wyczyszczono Twoje preferencje.')
                        await refreshAll()
                    }}
                >
                    <p>Usuniemy zapisane zainteresowania, potrzeby, preferencje, budżet i języki.</p>
                    <p>Imię i rok urodzenia zostaną. Preferencje możesz w każdej chwili ustawić ponownie.</p>
                </ConfirmDialog>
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
