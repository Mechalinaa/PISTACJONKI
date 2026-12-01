
import {
    Compass,
    CalendarDays,
    Bookmark,
    Settings,
    Sparkles,
    ChevronRight,
    Users,
    X,
} from 'lucide-react'

import './layout.css'

type SidebarProps = {
    activePage: string
    setActivePage: (page: string) => void
    mobileMenu: boolean
    setMobileMenu: (value: boolean) => void
    // Imię zalogowanego użytkownika; null = gość (minimalne menu)
    userName: string | null
}

const navigation = [
    { name: 'Odkrywaj', icon: Compass },
    { name: 'Mój plan', icon: CalendarDays },
    { name: 'Zapisane', icon: Bookmark },
    { name: 'Profile i grupy', icon: Users },
    { name: 'Ustawienia', icon: Settings },
]

// Gość widzi tylko Odkrywaj – bez zablokowanych pozycji i kłódek
const guestNavigation = navigation.filter((item) => item.name === 'Odkrywaj')

function Sidebar({
                     activePage,
                     setActivePage,
                     mobileMenu,
                     setMobileMenu,
                     userName,
                 }: SidebarProps) {
    const isGuest = userName === null
    const items = isGuest ? guestNavigation : navigation

    const goTo = (page: string) => {
        setActivePage(page)
        setMobileMenu(false)
    }

    return (
        <>
            <aside className={`sidebar ${isGuest ? 'sidebar-guest' : ''} ${mobileMenu ? 'sidebar-open' : ''}`}>
                <div className="brand">
                    <div className="brand-icon">
                        <Sparkles size={23} />
                    </div>

                    <div>
                        <span className="brand-name">smartapp</span>
                        <span className="brand-caption">GDAŃSK NA DZIŚ</span>
                    </div>

                    <button
                        className="mobile-close"
                        onClick={() => setMobileMenu(false)}
                        aria-label="Zamknij menu"
                    >
                        <X size={20} />
                    </button>
                </div>

                <nav className="nav-section" aria-label="Menu główne">
                    {!isGuest && <span className="nav-label">MENU GŁÓWNE</span>}

                    {items.map((item) => {
                        const Icon = item.icon

                        return (
                            <button
                                key={item.name}
                                className={`nav-item ${
                                    activePage === item.name ? 'active' : ''
                                }`}
                                onClick={() => goTo(item.name)}
                                aria-current={activePage === item.name ? 'page' : undefined}
                            >
                                <Icon size={19} />
                                <span>{item.name}</span>

                                {activePage === item.name && (
                                    <ChevronRight className="nav-arrow" size={16} />
                                )}
                            </button>
                        )
                    })}
                </nav>

                {/* Dół menu tylko po zalogowaniu: wskazówka i karta prowadząca do „Moje konto” (/konto) */}
                {!isGuest && (
                    <div className="sidebar-bottom">
                        <div className="sidebar-tip">
                            <div className="tip-icon">
                                <Sparkles size={18} />
                            </div>

                            <strong>Odkrywaj więcej!</strong>
                            <p>
                                Nie pozwól, żeby ciekawy dzień przeszedł Ci koło nosa.
                            </p>
                        </div>

                        <button
                            type="button"
                            className={`sidebar-footer sidebar-account ${
                                activePage === 'Moje konto' ? 'active' : ''
                            }`}
                            onClick={() => goTo('Moje konto')}
                            aria-label={`Moje konto: ${userName}`}
                            aria-current={activePage === 'Moje konto' ? 'page' : undefined}
                        >
                            <div className="avatar">{userName.charAt(0).toUpperCase()}</div>
                            <div className="sidebar-account-text">
                                <strong>{userName}</strong>
                                <span>Moje konto</span>
                            </div>
                            <ChevronRight className="sidebar-account-arrow" size={16} aria-hidden="true" />
                        </button>
                    </div>
                )}
            </aside>

            {mobileMenu && (
                <button
                    className="mobile-overlay"
                    onClick={() => setMobileMenu(false)}
                    aria-label="Zamknij menu"
                />
            )}
        </>
    )
}

export default Sidebar
