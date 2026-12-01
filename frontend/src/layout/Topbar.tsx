
import {
    Accessibility,
    ChevronRight,
    Menu,
    Sparkles,
} from 'lucide-react'

import './layout.css'

type TopbarProps = {
    activePage: string
    accessibility: boolean
    setAccessibility: (value: boolean) => void
    setMobileMenu: (value: boolean) => void
    isGuest: boolean // widok gościa: logo na telefonie zamiast menu
    showAuthButtons: boolean // „Zaloguj się” i „Załóż konto”
    onLogin: () => void
    onRegister: () => void
    onHome: () => void
}

function Topbar({
                    activePage,
                    accessibility,
                    setAccessibility,
                    setMobileMenu,
                    isGuest,
                    showAuthButtons,
                    onLogin,
                    onRegister,
                    onHome,
                }: TopbarProps) {
    return (
        <header className={`topbar ${isGuest ? 'topbar-guest' : ''}`}>
            {isGuest ? (
                // Na telefonie gość nie ma menu (jest tylko Odkrywaj) – pokazujemy logo
                <button className="topbar-brand" onClick={onHome} aria-label="SmartApp – Odkrywaj">
                    <span className="brand-icon">
                        <Sparkles size={19} />
                    </span>
                    <span className="topbar-brand-text">
                        <span className="brand-name">smartapp</span>
                        <span className="brand-caption">GDAŃSK NA DZIŚ</span>
                    </span>
                </button>
            ) : (
                <button
                    className="mobile-menu-button"
                    onClick={() => setMobileMenu(true)}
                    aria-label="Otwórz menu"
                >
                    <Menu size={23} />
                </button>
            )}

            <div className="breadcrumb">
                <span>SmartApp</span>
                <ChevronRight size={15} />
                <strong>{activePage}</strong>
            </div>

            <div className="topbar-actions">
                <button
                    className={`accessibility-button ${
                        accessibility ? 'selected' : ''
                    }`}
                    onClick={() => setAccessibility(!accessibility)}
                    aria-pressed={accessibility}
                    aria-label="Dostępność"
                >
                    <Accessibility size={19} />
                    <span>Dostępność</span>
                </button>

                {showAuthButtons && (
                    <>
                        <button className="topbar-login" onClick={onLogin}>
                            Zaloguj się
                        </button>
                        <button className="topbar-register" onClick={onRegister}>
                            Załóż konto
                        </button>
                    </>
                )}
            </div>
        </header>
    )
}

export default Topbar
