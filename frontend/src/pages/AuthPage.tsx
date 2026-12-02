import { useState } from 'react'
import { PlugZap, Sparkles } from 'lucide-react'

import AuthPanel from '../features/auth/components/AuthPanel'
import { useAuth } from '../features/auth/useAuth'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'
import { LoadingBox } from '../components/LoadState'
import { IS_BACKEND_CONFIGURED } from '../services/apiConfig'
import type { AuthMode } from '../routes'
import { useTranslation } from 'react-i18next'

type AuthPageProps = {
    mode: AuthMode // 'login' = /logowanie, 'register' = /rejestracja
    onModeChange: (mode: AuthMode) => void
    onSuccess: () => void // powrót do strony, z której przyszedł użytkownik
}

// Osobna strona modułu Autoryzacja: logowanie i rejestracja (jeden formularz, dwie zakładki).
// Otwierają ją przyciski „Zaloguj się” / „Załóż konto” w górnym pasku
// oraz próba wejścia gościa na stronę wymagającą konta.
function AuthPage({ mode, onModeChange, onSuccess }: AuthPageProps) {
    const { t } = useTranslation()
    const { status } = useAuth()
    const [hasInvite] = useState(() => readPendingJoinCode() !== null)

    let content
    if (!IS_BACKEND_CONFIGURED) {
        content = (
            <div className="ui-empty">
                <div className="empty-icon">
                    <PlugZap size={24} />
                </div>
                <h3>{t('authPage.noBackendTitle')}</h3>
                <p>{t('authPage.noBackendText')}</p>
            </div>
        )
    } else if (status === 'loading') {
        content = <LoadingBox text={t('nav.checkingLogin')} />
    } else {
        content = (
            <AuthPanel
                mode={mode}
                onModeChange={onModeChange}
                intro={
                    hasInvite
                        ? t('authPage.invite')
                        : null
                }
                onSuccess={onSuccess}
            />
        )
    }

    return (
        <div className="dashboard">
            <section className="welcome-section auth-welcome">
                <div>
                    <span className="eyebrow">
                        <Sparkles size={15} />
                        {t('authPage.eyebrow')}
                    </span>
                    <h1>
                        {mode === 'register' ? t('authPage.join') : t('authPage.welcome')}{' '}
                        <span>{mode === 'register' ? t('authPage.toApp') : t('authPage.inApp')}</span>
                    </h1>
                    <p>{t('authPage.intro')}</p>
                </div>
            </section>

            {content}
        </div>
    )
}

export default AuthPage
