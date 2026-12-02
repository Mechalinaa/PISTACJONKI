import { CalendarCheck, CalendarDays, CloudRain, Compass, LogOut, Map, SlidersHorizontal, ChevronRight, Users, X } from 'lucide-react'

import type { PageName } from '../routes'
import './layout.css'

type SidebarProps = {
    activePage: PageName
    setActivePage: (page: PageName) => void
    mobileMenu: boolean
    setMobileMenu: (value: boolean) => void
    userName: string // menu boczne widzi tylko zalogowany użytkownik
    onSignOut: () => void
}

// Menu główne po zalogowaniu.
// Asystent głosowy NIE jest zakładką: ma własny przycisk widoczny na każdej stronie.
const navigation: { name: PageName; icon: typeof Compass; hint: string }[] = [
    { name: 'Odkrywaj', icon: Compass, hint: 'Wydarzenia dopasowane do Ciebie' },
    { name: 'Zaplanuj', icon: CalendarDays, hint: 'Plan dnia z agentem lub wyszukiwanie' },
    { name: 'Mój dzień', icon: CalendarCheck, hint: 'Wydarzenia, na które się wybierasz' },
    { name: 'Plan B', icon: CloudRain, hint: 'Alternatywny plan pod dachem na wypadek deszczu' },
    { name: 'Preferencje', icon: SlidersHorizontal, hint: 'Twoje zainteresowania i filtry' },
    { name: 'Mapa', icon: Map, hint: 'Wydarzenia na mapie' },
    { name: 'Grupy', icon: Users, hint: 'Bliscy i wspólne wyjścia' },
]

function Sidebar({ activePage, setActivePage, mobileMenu, setMobileMenu, userName, onSignOut }: SidebarProps) {
    const goTo = (page: PageName) => {
        setActivePage(page)
        setMobileMenu(false)
    }

    return (
        <>
            <aside className={`sidebar ${mobileMenu ? 'sidebar-open' : ''}`}>
                <div className="brand">
                    {/* alt="" – nazwa aplikacji stoi obok jako tekst, czytnik nie powtarza jej dwa razy */}
                    <img className="brand-logo" src="/logo-gdansk.svg" alt="" width="40" height="40" />

                    <div className="brand-text">
                        <span className="brand-name">GdańskSięDzieje</span>
                        <span className="brand-caption">GDAŃSK NA DZIŚ</span>
                    </div>

                    <button className="mobile-close" onClick={() => setMobileMenu(false)} aria-label="Zamknij menu">
                        <X size={20} />
                    </button>
                </div>

                <nav className="nav-section" aria-label="Menu główne">
                    <span className="nav-label">MENU GŁÓWNE</span>

                    {navigation.map((item) => {
                        const Icon = item.icon
                        const active = activePage === item.name

                        return (
                            <button
                                key={item.name}
                                className={`nav-item ${active ? 'active' : ''}`}
                                onClick={() => goTo(item.name)}
                                aria-current={active ? 'page' : undefined}
                                title={item.hint}
                            >
                                <Icon size={20} />
                                <span>{item.name}</span>

                                {active && <ChevronRight className="nav-arrow" size={16} />}
                            </button>
                        )
                    })}
                </nav>

                <div className="sidebar-bottom">
                    <div className="sidebar-footer sidebar-user">
                        <div className="avatar" aria-hidden="true">
                            {userName.charAt(0).toUpperCase()}
                        </div>
                        <div className="sidebar-account-text">
                            <span className="sidebar-user-caption">Zalogowano jako</span>
                            <strong>{userName}</strong>
                        </div>
                    </div>

                    <button type="button" className="sidebar-signout" onClick={onSignOut}>
                        <LogOut size={18} />
                        Wyloguj się
                    </button>
                </div>
            </aside>

            {mobileMenu && (
                <button className="mobile-overlay" onClick={() => setMobileMenu(false)} aria-label="Zamknij menu" />
            )}
        </>
    )
}

export default Sidebar
