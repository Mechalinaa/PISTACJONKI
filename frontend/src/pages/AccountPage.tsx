import { UserRound } from 'lucide-react'

import MyAccount from '../features/auth/components/MyAccount'
import { useAuth } from '../features/auth/useAuth'
import { useTranslation } from 'react-i18next'

type AccountPageProps = {
    onSignedOut: () => void // po wylogowaniu / usunięciu konta – widok gościa
}

// Strona „Moje konto” (/konto) – otwierana kartą użytkownika w Sidebarze.
// Chroniona w App.tsx: gość zamiast niej widzi logowanie.
function AccountPage({ onSignedOut }: AccountPageProps) {
    const { t } = useTranslation()
    const { status } = useAuth()

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">
                        <UserRound size={15} />
                        {t('authPage.eyebrow')}
                    </span>
                    <h1>{t('pages.account')}</h1>
                    <p>{t('account.pageIntro')}</p>
                </div>
            </section>

            {status === 'authenticated' && <MyAccount onSignedOut={onSignedOut} />}
        </div>
    )
}

export default AccountPage
