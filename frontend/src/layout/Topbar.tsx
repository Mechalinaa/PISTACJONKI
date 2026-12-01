
import {
    Accessibility,
    ChevronRight,
    Menu,
} from 'lucide-react'

type TopbarProps = {
    activePage: string
    accessibility: boolean
    setAccessibility: (value: boolean) => void
    setMobileMenu: (value: boolean) => void
}

function Topbar({
                    activePage,
                    accessibility,
                    setAccessibility,
                    setMobileMenu,
                }: TopbarProps) {
    return (
        <header className="topbar">
            <button
                className="mobile-menu-button"
                onClick={() => setMobileMenu(true)}
                aria-label="Otwórz menu"
            >
                <Menu size={23} />
            </button>

            <div className="breadcrumb">
                <span>SmartApp</span>
                <ChevronRight size={15} />
                <strong>{activePage}</strong>
            </div>

            <button
                className={`accessibility-button ${
                    accessibility ? 'selected' : ''
                }`}
                onClick={() => setAccessibility(!accessibility)}
            >
                <Accessibility size={19} />
                <span>Dostępność</span>
            </button>
        </header>
    )
}

export default Topbar
