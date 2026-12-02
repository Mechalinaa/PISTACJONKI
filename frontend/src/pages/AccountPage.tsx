import { UserRound } from 'lucide-react'

import MyAccount from '../features/auth/components/MyAccount'
import { useAuth } from '../features/auth/useAuth'

type AccountPageProps = {
    onSignedOut: () => void // po wylogowaniu / usunięciu konta – widok gościa
}

// Strona „Moje konto” (/konto) – otwierana kartą użytkownika w Sidebarze.
// Chroniona w App.tsx: gość zamiast niej widzi logowanie.
function AccountPage({ onSignedOut }: AccountPageProps) {
    const { status } = useAuth()

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">
                        <UserRound size={15} />
                        TWOJE KONTO
                    </span>
                    <h1>Moje konto</h1>
                    <p>Dane logowania, prywatność i zarządzanie kontem GdańskSięDzieje.</p>
                </div>
            </section>

            {status === 'authenticated' && <MyAccount onSignedOut={onSignedOut} />}
        </div>
    )
}

export default AccountPage
