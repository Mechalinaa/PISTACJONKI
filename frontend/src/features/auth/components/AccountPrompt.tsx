import { Bookmark, X } from 'lucide-react'
import { useTranslation } from 'react-i18next'

import '../auth.css'

type AccountPromptProps = {
    onLogin: () => void
    onRegister: () => void
    onClose: () => void
    title?: string
    message?: string
}

// Niewielki komunikat dla gościa, gdy użyje funkcji wymagającej konta
// (np. zapisania wydarzenia). Nie blokuje przeglądania.
function AccountPrompt({
    onLogin,
    onRegister,
    onClose,
    title,
    message,
}: AccountPromptProps) {
    const { t } = useTranslation()
    const shownTitle = title ?? t('accountPrompt.title')
    const shownMessage = message ?? t('accountPrompt.message')
    return (
        <div className="account-prompt" role="dialog" aria-label={shownTitle}>
            <div className="account-prompt-icon">
                <Bookmark size={18} />
            </div>

            <div className="account-prompt-body">
                <strong>{shownTitle}</strong>
                <p>{shownMessage}</p>

                <div className="account-prompt-actions">
                    <button type="button" className="topbar-login" onClick={onLogin}>
                        {t('nav.login')}
                    </button>
                    <button type="button" className="topbar-register" onClick={onRegister}>
                        {t('nav.register')}
                    </button>
                </div>
            </div>

            <button type="button" className="ui-icon-button account-prompt-close" onClick={onClose} aria-label={t('common.close')}>
                <X size={16} />
            </button>
        </div>
    )
}

export default AccountPrompt
