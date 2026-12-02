import { useState } from 'react'
import type { ReactNode } from 'react'
import { CircleAlert, CircleCheck, Clock3, EyeOff, LogOut, Pencil, ShieldCheck, ShieldOff, Trash2, UserRound } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import Modal from '../../../components/Modal'
import { describeApiError } from '../../../services/apiErrors'
import { formatDateTime } from '../../../utils/format'
import HealthConsent from '../../profiles/components/HealthConsent'
import { deleteAccount, giveHealthDataConsent, withdrawHealthDataConsent } from '../accountService'
import { useAuth } from '../useAuth'
import EditNameModal from './EditNameModal'
import { useTranslation } from 'react-i18next'
import '../auth.css'

type Dialog = 'editName' | 'giveConsent' | 'withdrawConsent' | 'deleteAccount' | null

type MyAccountProps = {
    onSignedOut: () => void // po wylogowaniu / usunięciu konta – powrót do widoku gościa
}

// Strona „Moje konto” (/konto): dane konta, prywatność i bezpieczeństwo, zarządzanie kontem.
// Korzysta z istniejących endpointów /api/me i /api/me/consents/health-data.
function MyAccount({ onSignedOut }: MyAccountProps) {
    const { t } = useTranslation()
    const { me, logout, refreshMe } = useAuth()
    const [dialog, setDialog] = useState<Dialog>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [success, setSuccess] = useState('')

    if (!me) return null

    // Po zapisie imienia: odświeżamy dane konta (strona i karta w Sidebarze) i pokazujemy potwierdzenie
    const handleNameSaved = async () => {
        await refreshMe()
        setDialog(null)
        setSuccess(t('account.my.nameChanged'))
        setTimeout(() => setSuccess(''), 4000)
    }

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

    const loginMethods = [me.hasPassword && t('account.my.methodPassword'), me.googleLinked && t('account.my.methodGoogle')].filter(Boolean)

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

            {success && (
                <div className="ui-alert success" role="status">
                    <CircleCheck size={17} />
                    {success}
                </div>
            )}

            {/* DANE KONTA */}
            <AccountSection icon={<UserRound size={18} />} title={t('account.my.data')}>
                <dl className="account-rows">
                    <div>
                        <dt>{t('account.editName.label')}</dt>
                        <dd>
                            {me.profile.displayName}
                            <button type="button" className="text-button" onClick={() => setDialog('editName')}>
                                <Pencil size={14} />
                                {t('account.my.editName')}
                            </button>
                        </dd>
                    </div>
                    <div>
                        <dt>{t('account.my.email')}</dt>
                        <dd>{me.email}</dd>
                    </div>
                    <div>
                        <dt>{t('account.my.loginMethods')}</dt>
                        <dd>{loginMethods.length > 0 ? loginMethods.join(' · ') : '—'}</dd>
                    </div>
                </dl>
            </AccountSection>

            {/* PRYWATNOŚĆ I BEZPIECZEŃSTWO */}
            <AccountSection
                icon={me.healthDataConsent ? <ShieldCheck size={18} /> : <ShieldOff size={18} />}
                title={t('account.my.privacy')}
            >
                <div className="account-consent-row">
                    <div>
                        <strong>{t('consent.aria')}</strong>
                        <p className="ui-muted">
                            {me.healthDataConsent
                                ? t('account.my.consentGiven', { date: me.healthDataConsentAt ? ` ${formatDateTime(me.healthDataConsentAt)}` : '' })
                                : t('account.my.consentMissing')}
                        </p>
                    </div>
                    <span className={`ui-badge ${me.healthDataConsent ? 'green' : ''}`}>
                        {me.healthDataConsent ? t('account.my.active') : t('account.my.noConsent')}
                    </span>
                </div>

                <div className="account-row-actions">
                    {me.healthDataConsent ? (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog('withdrawConsent')}>
                            {t('account.my.withdraw')}
                        </button>
                    ) : (
                        <button type="button" className="ui-button-outline" onClick={() => setDialog('giveConsent')}>
                            {t('account.my.give')}
                        </button>
                    )}
                </div>

                <ul className="account-info-list">
                    <li>
                        <EyeOff size={15} />
                        {t('account.my.needsVisibility')}
                    </li>
                    <li>
                        <Clock3 size={15} />
                        {t('account.my.sessionInfo')}
                    </li>
                </ul>
            </AccountSection>

            {/* ZARZĄDZANIE KONTEM */}
            <AccountSection icon={<LogOut size={18} />} title={t('account.my.manage')}>
                <div className="account-manage-row">
                    <div>
                        <strong>{t('nav.signOut')}</strong>
                        <p className="ui-muted">{t('account.my.signOutHint')}</p>
                    </div>
                    <button type="button" className="ui-button-outline" onClick={signOut}>
                        <LogOut size={15} />
                        {t('nav.signOut')}
                    </button>
                </div>

                <div className="account-manage-row danger">
                    <div>
                        <strong>{t('account.my.delete')}</strong>
                        <p className="ui-muted">{t('account.my.deleteHint')}</p>
                    </div>
                    <button type="button" className="ui-button-danger soft" onClick={() => setDialog('deleteAccount')}>
                        <Trash2 size={15} />
                        {t('account.my.delete')}
                    </button>
                </div>
            </AccountSection>

            {dialog === 'editName' && (
                <EditNameModal
                    currentName={me.profile.displayName}
                    onSaved={handleNameSaved}
                    onClose={() => setDialog(null)}
                />
            )}

            {dialog === 'giveConsent' && (
                <Modal title={t('consent.aria')} onClose={() => setDialog(null)}>
                    <HealthConsent onConsent={handleGiveConsent} confirmLabel={t('account.my.consentConfirm')} busy={busy} />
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
                    title={t('account.my.withdrawTitle')}
                    confirmLabel={t('account.my.withdraw')}
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await withdrawHealthDataConsent()
                        await refreshMe()
                    }}
                >
                    <p>
                        {t('account.my.withdrawText1')} <strong>{t('account.my.withdrawText2')}</strong>{' '}
                        {t('account.my.withdrawText3')}
                    </p>
                    <p>{t('account.my.withdrawIrreversible')}</p>
                </ConfirmDialog>
            )}

            {dialog === 'deleteAccount' && (
                <ConfirmDialog
                    title={t('account.my.deleteTitle')}
                    confirmLabel={t('account.my.deleteConfirm')}
                    onClose={() => setDialog(null)}
                    onConfirm={async () => {
                        await deleteAccount()
                        signOut()
                    }}
                >
                    <p>{t('account.my.deleteList')}</p>
                    <ul>
                        <li>{t('account.my.deleteItem1')}</li>
                        <li>{t('account.my.deleteItem2')}</li>
                        <li>{t('account.my.deleteItem3')}</li>
                    </ul>
                    <p>
                        {t('account.my.deleteGroups')}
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
