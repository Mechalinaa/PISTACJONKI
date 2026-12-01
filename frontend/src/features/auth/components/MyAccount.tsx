import { useState } from 'react'
import type { ReactNode } from 'react'
import { ChevronRight, CircleAlert, Clock3, EyeOff, LogOut, ShieldCheck, ShieldOff, Trash2, UserRound } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { formatDateTime } from '../../../utils/format'
import HealthConsent from '../../profiles/components/HealthConsent'
import { deleteAccount, giveHealthDataConsent, withdrawHealthDataConsent } from '../accountService'
import { useAuth } from '../useAuth'
import '../auth.css'

type Dialog = 'giveConsent' | 'withdrawConsent' | 'deleteAccount' | null

type MyAccountProps = {
    onSignedOut: () => void // po wylogowaniu / usunięciu konta – powrót do widoku gościa
    onEditProfile: () => void // imię zmienia się w profilu („Profile i grupy”)
}

// Strona „Moje konto” (/konto): dane konta, prywatność i bezpieczeństwo, zarządzanie kontem.
// Korzysta z istniejących endpointów /api/me i /api/me/consents/health-data.
function MyAccount({ onSignedOut, onEditProfile }: MyAccountProps) {
    const { me, logout, refreshMe } = useAuth()
    const [dialog, setDialog] = useState<Dialog>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')

    if (!me) return null

    const signOut = () => {
        logout()
        onSignedOut()
    }

    const handleGiveConsent = async () => {
        setBusy(true)
        setError('')
        try {
            await giveHealthDataConsent()
            await refreshMe()
            setDialog(null)
        } catch (err) {
            setError(describeApiError(err))
        } finally {
            setBusy(false)
        }
    }

    const loginMethods = [me.hasPassword && 'Email i hasło', me.googleLinked && 'Konto Google'].filter(Boolean)

    return (
        <div className="my-account">
            {/* NAGŁÓWEK KONTA */}
            <section className="my-account-hero">
                <div className="my-account-avatar" aria-hidden="true">
                    {me.profile.displayName.charAt(0).toUpperCase()}
                </div>
                <div>
                    <h2>{me.profile.displayName}</h2>
                    <p>{me.email}</p>
                </div>
            </section>

            {/* DANE KONTA */}
            <AccountSection icon={<UserRound size={18} />} title="Dane konta">
                <dl className="account-rows">
                    <div>
                        <dt>Imię</dt>
                        <dd>
                            {me.profile.displayName}
                            <button type="button" className="text-button" onClick={onEditProfile}>
                                Zmień w profilu
                                <ChevronRight size={14} />
                            </button>
                        </dd>
                    </div>
                    <div>
                        <dt>Adres email</dt>
                        <dd>{me.email}</dd>
                    </div>
                    <div>
                        <dt>Logowanie</dt>
                        <dd>{loginMethods.length > 0 ? loginMethods.join(' · ') : '—'}</dd>
                    </div>
                </dl>
            </AccountSection>

            {/* PRYWATNOŚĆ I BEZPIECZEŃSTWO */}
            <AccountSection
                icon={me.healthDataConsent ? <ShieldCheck size={18} /> : <ShieldOff size={18} />}
                title="Prywatność i bezpieczeństwo"
            >
                <div className="account-consent-row">
                    <div>
                        <strong>Zgoda na dane o zdrowiu</strong>
                        <p className="ui-muted">
                            {me.healthDataConsent
                                ? `Wyrażona${me.healthDataConsentAt ? ` ${formatDateTime(me.healthDataConsentAt)}` : ''}. Możesz zapisywać potrzeby (np. wózek, pętla indukcyjna) w profilach.`
                                : 'Bez zgody nie zapiszesz potrzeb zdrowotnych w profilach swoich ani podopiecznych.'}
                        </p>
                    </div>
                    <span className={`ui-badge ${me.healthDataConsent ? 'green' : ''}`}>
                        {me.healthDataConsent ? 'Aktywna' : 'Brak zgody'}
                    </span>
                </div>

                <div className="account-row-actions">
                    {me.healthDataConsent ? (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog('withdrawConsent')}>
                            Wycofaj zgodę
                        </button>
                    ) : (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog('giveConsent')}>
                            Wyraź zgodę
                        </button>
                    )}
                </div>

                <ul className="account-info-list">
                    <li>
                        <EyeOff size={15} />
                        Twoje potrzeby są widoczne dla grup tylko wtedy, gdy włączysz to w edycji profilu.
                    </li>
                    <li>
                        <Clock3 size={15} />
                        Ze względów bezpieczeństwa sesja wygasa po 24 godzinach – potem zaloguj się ponownie.
                    </li>
                </ul>
            </AccountSection>

            {/* ZARZĄDZANIE KONTEM */}
            <AccountSection icon={<LogOut size={18} />} title="Zarządzanie kontem">
                <div className="account-manage-row">
                    <div>
                        <strong>Wyloguj się</strong>
                        <p className="ui-muted">Zakończ sesję na tym urządzeniu.</p>
                    </div>
                    <button type="button" className="ui-button-outline" onClick={signOut}>
                        <LogOut size={15} />
                        Wyloguj się
                    </button>
                </div>

                <div className="account-manage-row danger">
                    <div>
                        <strong>Usuń konto</strong>
                        <p className="ui-muted">Trwale usuwa konto, Twój profil i profile podopiecznych.</p>
                    </div>
                    <button type="button" className="ui-button-danger soft" onClick={() => setDialog('deleteAccount')}>
                        <Trash2 size={15} />
                        Usuń konto
                    </button>
                </div>
            </AccountSection>

            {dialog === 'giveConsent' && (
                <Modal title="Zgoda na dane o zdrowiu" onClose={() => setDialog(null)}>
                    <HealthConsent onConsent={handleGiveConsent} confirmLabel="Wyrażam zgodę" busy={busy} />
                    {error && (
                        <div className="ui-alert error" role="alert">
                            <CircleAlert size={17} />
                            {error}
                        </div>
                    )}
                </Modal>
            )}

            {dialog === 'withdrawConsent' && (
                <ConfirmDialog
                    title="Wycofać zgodę?"
                    confirmLabel="Wycofaj zgodę"
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await withdrawHealthDataConsent()
                        await refreshMe()
                    }}
                >
                    <p>
                        Usuniemy <strong>wszystkie zapisane potrzeby i ograniczenia</strong> z Twojego profilu
                        oraz z profili wszystkich Twoich podopiecznych. Zainteresowania i preferencje zostaną.
                    </p>
                    <p>Tej operacji nie da się cofnąć – potrzeby trzeba będzie zaznaczyć ponownie.</p>
                </ConfirmDialog>
            )}

            {dialog === 'deleteAccount' && (
                <ConfirmDialog
                    title="Usunąć konto?"
                    confirmLabel="Usuń konto na zawsze"
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await deleteAccount()
                        signOut()
                    }}
                >
                    <p>Usuniemy na zawsze:</p>
                    <ul>
                        <li>Twoje konto i profil,</li>
                        <li>profile wszystkich Twoich podopiecznych,</li>
                        <li>Twoje członkostwa w grupach.</li>
                    </ul>
                    <p>
                        Grupy, których jesteś właścicielem, przejmie najdłużej obecny inny użytkownik. Jeśli nikogo
                        takiego nie ma, grupa zostanie usunięta.
                    </p>
                </ConfirmDialog>
            )}
        </div>
    )
}

// Jedna sekcja strony konta
function AccountSection({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) {
    return (
        <section className="ui-card account-section">
            <h3 className="account-section-title">
                <span className="account-section-icon">{icon}</span>
                {title}
            </h3>
            {children}
        </section>
    )
}

export default MyAccount
