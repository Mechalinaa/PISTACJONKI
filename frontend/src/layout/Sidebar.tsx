import { CalendarCheck, CalendarDays, CloudRain, Compass, LogOut, Map, SlidersHorizontal, ChevronRight, Users, X } from 'lucide-react'

import { useTranslation } from 'react-i18next'

import { pageLabelKey } from '../routes'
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
// hint = klucz tłumaczenia (nav.hints.*)
const navigation: { name: PageName; icon: typeof Compass; hint: string }[] = [
    { name: 'Odkrywaj', icon: Compass, hint: 'discover' },
    { name: 'Zaplanuj', icon: CalendarDays, hint: 'plan' },
    { name: 'Mój dzień', icon: CalendarCheck, hint: 'myDay' },
    { name: 'Plan B', icon: CloudRain, hint: 'planB' },
    { name: 'Preferencje', icon: SlidersHorizontal, hint: 'preferences' },
    { name: 'Mapa', icon: Map, hint: 'map' },
    { name: 'Grupy', icon: Users, hint: 'groups' },
]

function Sidebar({ activePage, setActivePage, mobileMenu, setMobileMenu, userName, onSignOut }: SidebarProps) {
    const { t } = useTranslation()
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
                        <span className="brand-caption">{t('nav.caption')}</span>
                    </div>

                    <button className="mobile-close" onClick={() => setMobileMenu(false)} aria-label={t('nav.closeMenu')}>
                        <X size={20} />
                    </button>
                </div>

                <nav className="nav-section" aria-label={t('nav.mainMenu')}>
                    <span className="nav-label">{t('nav.mainMenuLabel')}</span>

                    {navigation.map((item) => {
                        const Icon = item.icon
                        const active = activePage === item.name

                        return (
                            <button
                                key={item.name}
                                className={`nav-item ${active ? 'active' : ''}`}
                                onClick={() => goTo(item.name)}
                                aria-current={active ? 'page' : undefined}
                                title={t(`nav.hints.${item.hint}`)}
                            >
                                <Icon size={20} />
                                <span>{t(pageLabelKey(item.name))}</span>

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
                            <span className="sidebar-user-caption">{t('nav.signedInAs')}</span>
                            <strong>{userName}</strong>
                        </div>
                    </div>

                    <button type="button" className="sidebar-signout" onClick={onSignOut}>
                        <LogOut size={18} />
                        {t('nav.signOut')}
                    </button>
                </div>
            </aside>

            {mobileMenu && (
                <button className="mobile-overlay" onClick={() => setMobileMenu(false)} aria-label={t('nav.closeMenu')} />
            )}
        </>
    )
}

export default Sidebar
