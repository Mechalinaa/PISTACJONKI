import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, Info, KeyRound, Lock, Mail, UserRound } from 'lucide-react'

import { describeApiError, describeFieldErrors } from '../../../services/apiErrors'
import { GOOGLE_CLIENT_ID } from '../../../services/apiConfig'
import { useAuth } from '../useAuth'
import GoogleSignInButton from './GoogleSignInButton'
import type { AuthMode } from '../../../routes'
import { useTranslation } from 'react-i18next'
import '../auth.css'

type AuthPanelProps = {
    // Dodatkowa informacja nad formularzem, np. o czekającym zaproszeniu do grupy
    intro?: string | null
    // Aktywna zakładka (z adresu /logowanie albo /rejestracja) i jej zmiana
    mode: AuthMode
    onModeChange: (mode: AuthMode) => void
    // Wywoływane po udanym logowaniu / rejestracji (np. powrót do poprzedniej strony)
    onSuccess: () => void
}

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

// Formularz logowania / rejestracji (moduł Autoryzacja, strona „Logowanie”).
// Po sukcesie wywołuje onSuccess – strona wraca tam, skąd użytkownik przyszedł.
function AuthPanel({ intro, mode, onModeChange, onSuccess }: AuthPanelProps) {
    const { t } = useTranslation()
    const { login, register, loginWithGoogle, notice } = useAuth()

    const [email, setEmail] = useState('')
    const [password, setPassword] = useState('')
    const [displayName, setDisplayName] = useState('')
    const [errors, setErrors] = useState<Record<string, string>>({})
    const [apiError, setApiError] = useState('')
    const [busy, setBusy] = useState(false)

    const switchMode = (next: AuthMode) => {
        onModeChange(next)
        setErrors({})
        setApiError('')
    }

    // Walidacja zgodna z backendem (RegisterRequest / LoginRequest)
    const validate = (): Record<string, string> => {
        const result: Record<string, string> = {}
        if (!EMAIL_PATTERN.test(email.trim())) result.email = t('authPanel.errors.email')

        if (!password) {
            result.password = t('authPanel.errors.passwordRequired')
        } else if (mode === 'register') {
            // Backend: 8–72 znaki, BCrypt liczy maks. 72 bajty
            if (password.length < 8) result.password = t('authPanel.errors.passwordShort')
            else if (new TextEncoder().encode(password).length > 72) {
                result.password = t('authPanel.errors.passwordLong')
            }
        }

        if (mode === 'register') {
            if (!displayName.trim()) result.displayName = t('authPanel.errors.nameRequired')
            else if (displayName.trim().length > 100) result.displayName = t('authPanel.errors.nameLong')
        }
        return result
    }

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        const found = validate()
        setErrors(found)
        setApiError('')
        if (Object.keys(found).length > 0) return

        setBusy(true)
        try {
            if (mode === 'login') {
                await login(email.trim(), password)
            } else {
                await register({ email: email.trim(), password, displayName: displayName.trim() })
            }
            onSuccess()
        } catch (error) {
            const fields = describeFieldErrors(error)
            setApiError(
                fields.length > 0
                    ? `${describeApiError(error)} (${fields.join(', ')})`
                    : describeApiError(error)
            )
            setBusy(false)
        }
    }

    const handleGoogle = async (idToken: string) => {
        setApiError('')
        try {
            await loginWithGoogle(idToken)
            onSuccess()
        } catch (error) {
            setApiError(describeApiError(error))
        }
    }

    return (
        <section className="planning-card auth-card">
            <div className="card-heading">
                <div className="heading-icon">
                    <KeyRound size={21} />
                </div>
                <div>
                    <h2>{mode === 'login' ? t('nav.login') : t('nav.register')}</h2>
                    <p>{t('authPanel.intro')}</p>
                </div>
            </div>

            {intro && (
                <div className="ui-alert info">
                    <Info size={17} />
                    <span>{intro}</span>
                </div>
            )}

            {notice && (
                <div className="ui-alert warning" role="status">
                    <Info size={17} />
                    {notice}
                </div>
            )}

            <div className="ui-tabs auth-tabs" role="tablist" aria-label={t('authPanel.tabsAria')}>
                <button
                    type="button"
                    role="tab"
                    aria-selected={mode === 'login'}
                    onClick={() => switchMode('login')}
                >
                    {t('pages.login')}
                </button>
                <button
                    type="button"
                    role="tab"
                    aria-selected={mode === 'register'}
                    onClick={() => switchMode('register')}
                >
                    {t('authPanel.registration')}
                </button>
            </div>

            <form className="ui-form auth-form" onSubmit={handleSubmit} noValidate>
                {mode === 'register' && (
                    <div className="form-field">
                        <label htmlFor="auth-name">
                            <UserRound size={16} />
                            {t('authPanel.name')}
                        </label>
                        <input
                            id="auth-name"
                            type="text"
                            autoComplete="given-name"
                            value={displayName}
                            maxLength={100}
                            onChange={(e) => setDisplayName(e.target.value)}
                            aria-invalid={Boolean(errors.displayName)}
                        />
                        {errors.displayName && <span className="ui-field-error">{errors.displayName}</span>}
                    </div>
                )}

                <div className="form-field">
                    <label htmlFor="auth-email">
                        <Mail size={16} />
                        Email
                    </label>
                    <input
                        id="auth-email"
                        type="email"
                        autoComplete="email"
                        value={email}
                        onChange={(e) => setEmail(e.target.value)}
                        aria-invalid={Boolean(errors.email)}
                    />
                    {errors.email && <span className="ui-field-error">{errors.email}</span>}
                </div>

                <div className="form-field">
                    <label htmlFor="auth-password">
                        <Lock size={16} />
                        {t('errors.fields.password')}
                    </label>
                    <input
                        id="auth-password"
                        type="password"
                        autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                        value={password}
                        onChange={(e) => setPassword(e.target.value)}
                        aria-invalid={Boolean(errors.password)}
                    />
                    {errors.password ? (
                        <span className="ui-field-error">{errors.password}</span>
                    ) : (
                        mode === 'register' && <span className="ui-field-hint">{t('authPanel.passwordHint')}</span>
                    )}
                </div>

                {apiError && (
                    <div className="ui-alert error" role="alert">
                        <CircleAlert size={17} />
                        {apiError}
                    </div>
                )}

                <button className="submit-button auth-submit" type="submit" disabled={busy}>
                    {busy ? t('common.wait') : mode === 'login' ? t('nav.login') : t('nav.register')}
                </button>
            </form>

            {GOOGLE_CLIENT_ID && (
                <>
                    <div className="auth-divider">
                        <span>{t('authPanel.or')}</span>
                    </div>
                    <GoogleSignInButton onCredential={handleGoogle} />
                </>
            )}

            <p className="auth-muted auth-footnote">
                {t('authPanel.footnote')}
            </p>
        </section>
    )
}

export default AuthPanel
