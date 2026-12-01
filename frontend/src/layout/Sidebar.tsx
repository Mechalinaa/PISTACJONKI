
import {
    Compass,
    CalendarDays,
    Bookmark,
    Settings,
    Sparkles,
    ChevronRight,
    X,
} from 'lucide-react'

type SidebarProps = {
    activePage: string
    setActivePage: (page: string) => void
    mobileMenu: boolean
    setMobileMenu: (value: boolean) => void
}

const navigation = [
    { name: 'Odkrywaj', icon: Compass },
    { name: 'Mój plan', icon: CalendarDays },
    { name: 'Zapisane', icon: Bookmark },
    { name: 'Profile i grupy', icon: Users },
    { name: 'Ustawienia', icon: Settings },
]

import { Users } from 'lucide-react'

function Sidebar({
                     activePage,
                     setActivePage,
                     mobileMenu,
                     setMobileMenu,
                 }: SidebarProps) {
    return (
        <>
            <aside className={`sidebar ${mobileMenu ? 'sidebar-open' : ''}`}>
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

                <div className="nav-section">
                    <span className="nav-label">MENU GŁÓWNE</span>

                    {navigation.map((item) => {
                        const Icon = item.icon

                        return (
                            <button
                                key={item.name}
                                className={`nav-item ${
                                    activePage === item.name ? 'active' : ''
                                }`}
                                onClick={() => {
                                    setActivePage(item.name)
                                    setMobileMenu(false)
                                }}
                            >
                                <Icon size={19} />
                                <span>{item.name}</span>

                                {activePage === item.name && (
                                    <ChevronRight className="nav-arrow" size={16} />
                                )}
                            </button>
                        )
                    })}
                </div>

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

                    <div className="sidebar-footer">
                        <div className="avatar">G</div>
                        <div>
                            <strong>Gość</strong>
                            <span>Miło Cię widzieć!</span>
                        </div>
                    </div>
                </div>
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
