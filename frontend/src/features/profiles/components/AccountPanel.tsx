import { useState } from 'react'
import { CircleAlert, LogOut, ShieldCheck, ShieldOff, Trash2 } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { formatDateTime } from '../../../utils/format'
import type { Me } from '../types/profile'
import { deleteAccount, giveHealthDataConsent, withdrawHealthDataConsent } from '../services/profilesService'
import HealthConsent from './HealthConsent'

type AccountPanelProps = {
    me: Me
    onLogout: () => void
    onConsentChanged: () => Promise<void> // odświeża konto i profile
    onAccountDeleted: () => void
}

type Dialog = 'giveConsent' | 'withdrawConsent' | 'deleteAccount' | null

// Konto: email, sposób logowania, zgoda zdrowotna, wylogowanie i usunięcie konta
function AccountPanel({ me, onLogout, onConsentChanged, onAccountDeleted }: AccountPanelProps) {
    const [dialog, setDialog] = useState<Dialog>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')

    const handleGiveConsent = async () => {
        setBusy(true)
        setError('')
        try {
            await giveHealthDataConsent()
            await onConsentChanged()
            setDialog(null)
        } catch (err) {
            setError(describeApiError(err))
        } finally {
            setBusy(false)
        }
    }

    return (
        <section className="ui-card account-panel">
            <div className="account-main">
                <div className="profile-avatar self" aria-hidden="true">
                    {me.profile.displayName.charAt(0).toUpperCase()}
                </div>
                <div>
                    <strong>{me.profile.displayName}</strong>
                    <span>{me.email}</span>
                    <div className="account-badges">
                        {me.hasPassword && <span className="ui-badge">Logowanie hasłem</span>}
                        {me.googleLinked && <span className="ui-badge">Konto Google</span>}
                    </div>
                </div>
            </div>

            <div className="account-consent">
                {me.healthDataConsent ? (
                    <>
                        <span className="account-consent-status given">
                            <ShieldCheck size={16} />
                            Zgoda na dane o zdrowiu
                            {me.healthDataConsentAt && <small>od {formatDateTime(me.healthDataConsentAt)}</small>}
                        </span>
                        <button type="button" className="text-button" onClick={() => setDialog('withdrawConsent')}>
                            Wycofaj zgodę
                        </button>
                    </>
                ) : (
                    <>
                        <span className="account-consent-status">
                            <ShieldOff size={16} />
                            Brak zgody na dane o zdrowiu
                        </span>
                        <button type="button" className="text-button" onClick={() => setDialog('giveConsent')}>
                            Wyraź zgodę
                        </button>
                    </>
                )}
            </div>

            <div className="account-actions">
                <button type="button" className="ui-button-outline" onClick={onLogout}>
                    <LogOut size={15} />
                    Wyloguj
                </button>
                <button type="button" className="ui-button-danger soft" onClick={() => setDialog('deleteAccount')}>
                    <Trash2 size={15} />
                    Usuń konto
                </button>
            </div>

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
                        await onConsentChanged()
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
                        onAccountDeleted()
                    }}
                >
                    <p>Usuniemy na zawsze:</p>
                    <ul>
                        <li>Twoje konto i profil,</li>
                        <li>profile wszystkich Twoich podopiecznych,</li>
                        <li>Twoje członkostwa w grupach.</li>
                    </ul>
                    <p>
                        Grupy, których jesteś właścicielem, przejmie najdłużej obecny inny użytkownik. Jeśli
                        nikogo takiego nie ma, grupa zostanie usunięta.
                    </p>
                </ConfirmDialog>
            )}
        </section>
    )
}

export default AccountPanel
