import { useState } from 'react'
import { PlugZap, Sparkles } from 'lucide-react'

import AuthPanel from '../features/auth/components/AuthPanel'
import { useAuth } from '../features/auth/useAuth'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'
import { LoadingBox } from '../components/LoadState'
import { IS_BACKEND_CONFIGURED } from '../services/apiConfig'
import type { AuthMode } from '../routes'

type AuthPageProps = {
    mode: AuthMode // 'login' = /logowanie, 'register' = /rejestracja
    onModeChange: (mode: AuthMode) => void
    onSuccess: () => void // powrót do strony, z której przyszedł użytkownik
}

// Osobna strona modułu Autoryzacja: logowanie i rejestracja (jeden formularz, dwie zakładki).
// Otwierają ją przyciski „Zaloguj się” / „Załóż konto” w górnym pasku
// oraz próba wejścia gościa na stronę wymagającą konta.
function AuthPage({ mode, onModeChange, onSuccess }: AuthPageProps) {
    const { status } = useAuth()
    const [hasInvite] = useState(() => readPendingJoinCode() !== null)

    let content
    if (!IS_BACKEND_CONFIGURED) {
        content = (
            <div className="ui-empty">
                <div className="empty-icon">
                    <PlugZap size={24} />
                </div>
                <h3>Logowanie wymaga połączenia z serwerem</h3>
                <p>Ustaw VITE_API_URL w pliku frontend/.env.local i uruchom aplikację ponownie.</p>
            </div>
        )
    } else if (status === 'loading') {
        content = <LoadingBox text="Sprawdzam logowanie…" />
    } else {
        content = (
            <AuthPanel
                mode={mode}
                onModeChange={onModeChange}
                intro={
                    hasInvite
                        ? 'Masz zaproszenie do grupy. Zaloguj się lub załóż konto – potem dokończymy dołączanie.'
                        : null
                }
                onSuccess={onSuccess}
            />
        )
    }

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">
                        <Sparkles size={15} />
                        TWOJE KONTO
                    </span>
                    <h1>
                        {mode === 'register' ? 'Dołącz' : 'Witaj'}
                        <br />
                        <span>{mode === 'register' ? 'do GdańskSięDzieje' : 'w GdańskSięDzieje'}</span>
                    </h1>
                    <p>Z kontem zapiszesz swój profil, ulubione wydarzenia i wspólne grupy z bliskimi.</p>
                </div>
            </section>

            {content}
        </div>
    )
}

export default AuthPage
