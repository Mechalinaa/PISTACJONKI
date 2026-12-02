import { Accessibility, ChevronRight, Menu, MessageCircle } from 'lucide-react'

import { useTranslation } from 'react-i18next'

import { pageLabelKey } from '../routes'
import type { PageName } from '../routes'
import LanguageToggle from './LanguageToggle'
import './layout.css'

type TopbarProps = {
    activePage: PageName
    accessibilityOpen: boolean
    onOpenAccessibility: () => void // panel „Dostępność”
    showAgentButton: boolean // „Porozmawiaj z agentem” – poza stroną główną gościa (tam jest duży przycisk)
    onOpenAgent: () => void
    setMobileMenu: (value: boolean) => void
    isGuest: boolean // gość nie ma menu bocznego – w pasku jest logo
    showAuthButtons: boolean // „Zaloguj się” i „Załóż konto”
    onLogin: () => void
    onRegister: () => void
    onHome: () => void
}

function Topbar({
    activePage,
    accessibilityOpen,
    onOpenAccessibility,
    showAgentButton,
    onOpenAgent,
    setMobileMenu,
    isGuest,
    showAuthButtons,
    onLogin,
    onRegister,
    onHome,
}: TopbarProps) {
    const { t } = useTranslation()
    return (
        <header className={`topbar ${isGuest ? 'topbar-guest' : ''}`}>
            {isGuest ? (
                <button className="topbar-brand" onClick={onHome} aria-label={t('nav.homeAria')}>
                    {/* alt="" – nazwa aplikacji stoi obok jako tekst (jak w Sidebar) */}
                    <img className="brand-logo topbar-logo" src="/logo-gdansk.svg" alt="" width="36" height="36" />
                    <span className="topbar-brand-text">
                        <span className="brand-name">GdańskSięDzieje</span>
                    </span>
                </button>
            ) : (
                <>
                    <button className="mobile-menu-button" onClick={() => setMobileMenu(true)} aria-label={t('nav.openMenu')}>
                        <Menu size={23} />
                    </button>

                    <nav className="breadcrumb" aria-label={t('nav.youAreHere')}>
                        <span>GdańskSięDzieje</span>
                        <ChevronRight size={15} aria-hidden="true" />
                        <strong aria-current="page">{t(pageLabelKey(activePage))}</strong>
                    </nav>
                </>
            )}

            <div className="topbar-actions">
                {showAgentButton && (
                    <button
                        className="topbar-agent"
                        onClick={onOpenAgent}
                        aria-haspopup="dialog"
                        aria-label={t('nav.talkToAgent')}
                    >
                        <MessageCircle size={19} aria-hidden="true" />
                        <span>{t('nav.talkToAgent')}</span>
                    </button>
                )}

                <button
                    className={`accessibility-button ${accessibilityOpen ? 'selected' : ''}`}
                    onClick={onOpenAccessibility}
                    aria-haspopup="dialog"
                    aria-expanded={accessibilityOpen}
                >
                    <Accessibility size={20} aria-hidden="true" />
                    <span>{t('nav.accessibility')}</span>
                </button>

                <LanguageToggle />

                {showAuthButtons && (
                    <>
                        <button className="topbar-login" onClick={onLogin}>
                            {t('nav.login')}
                        </button>
                        <button className="topbar-register" onClick={onRegister}>
                            {t('nav.register')}
                        </button>
                    </>
                )}
            </div>
        </header>
    )
}

export default Topbar
