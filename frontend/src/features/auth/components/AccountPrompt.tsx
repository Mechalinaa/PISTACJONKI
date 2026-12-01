import { Bookmark, X } from 'lucide-react'

import '../auth.css'

type AccountPromptProps = {
    onLogin: () => void
    onRegister: () => void
    onClose: () => void
}

// Niewielki komunikat dla gościa, gdy użyje funkcji wymagającej konta
// (np. zapisania wydarzenia). Nie blokuje przeglądania.
function AccountPrompt({ onLogin, onRegister, onClose }: AccountPromptProps) {
    return (
        <div className="account-prompt" role="dialog" aria-label="Zapisywanie wymaga konta">
            <div className="account-prompt-icon">
                <Bookmark size={18} />
            </div>

            <div className="account-prompt-body">
                <strong>Zapisuj wydarzenia na później</strong>
                <p>Załóż darmowe konto, żeby zapisywać wydarzenia i planować dzień.</p>

                <div className="account-prompt-actions">
                    <button type="button" className="topbar-login" onClick={onLogin}>
                        Zaloguj się
                    </button>
                    <button type="button" className="topbar-register" onClick={onRegister}>
                        Załóż konto
                    </button>
                </div>
            </div>

            <button type="button" className="ui-icon-button account-prompt-close" onClick={onClose} aria-label="Zamknij">
                <X size={16} />
            </button>
        </div>
    )
}

export default AccountPrompt
