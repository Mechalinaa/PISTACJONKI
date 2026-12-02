import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'

import Sidebar from './layout/Sidebar'
import Topbar from './layout/Topbar'

import PreferencesPage from './pages/PreferencesPage'
import GroupsPage from './pages/GroupsPage'
import MyPlanPage from './pages/MyPlanPage'
import SavedPage from './pages/SavedPage'
import SettingsPage from './pages/SettingsPage'
import AuthPage from './pages/AuthPage'
import AccountPage from './pages/AccountPage'
import HomePage from './pages/HomePage'
import SearchPage from './pages/SearchPage'
import GuestMapPage from './pages/GuestMapPage'
import DiscoverFeedPage from './pages/DiscoverFeedPage'
import VoiceAssistant from './features/voice/components/VoiceAssistant'
import { openVoiceAssistant } from './features/voice/voiceEvents'
import AccessibilityPanel from './features/accessibility/AccessibilityPanel'
import { useAccessibilitySettings } from './features/accessibility/accessibilitySettings'

import { useAuth } from './features/auth/useAuth'
import { ErrorBox, LoadingBox } from './components/LoadState'
import { ApiError, NETWORK_ERROR } from './services/apiClient'
import { getInitialRoute, isProtected, parseRoute, pathOf } from './routes'
import PlanPage from './pages/PlanPage'
import DiscoverPage from './pages/DiscoverPage'
import MyDayPage from './pages/MyDayPage'
import type { AuthMode, PageName, Route } from './routes'

import './App.css'

function App() {
  const { t } = useTranslation()
  const { status, me, retry, logout } = useAuth()
  const [route, setRoute] = useState<Route>(getInitialRoute)
  // Ustawienia dostępności (panel w górnym pasku) – zapisywane na tym urządzeniu, także dla gościa
  const a11y = useAccessibilitySettings()
  const [a11yOpen, setA11yOpen] = useState(false)
  const [mobileMenu, setMobileMenu] = useState(false)

  const isAuthenticated = status === 'authenticated'

  // Gość na chronionej stronie widzi logowanie; po zalogowaniu od razu tę stronę
  const needsLogin = isProtected(route.page) && status === 'anonymous'

  // Strona faktycznie pokazana (podświetlenie w menu, okruszki, adres URL)
  let shownPage: PageName = route.page
  if (needsLogin) shownPage = 'Logowanie'
  else if (route.page === 'Logowanie' && isAuthenticated) shownPage = route.returnTo ?? 'Odkrywaj'

  // Adres w przeglądarce zawsze odpowiada pokazanej stronie
  const shownPath = pathOf(shownPage, route.authMode)
  useEffect(() => {
    if (window.location.pathname !== shownPath) window.history.replaceState(null, '', shownPath)
  }, [shownPath])

  // Przyciski „Wstecz” / „Dalej” w przeglądarce
  useEffect(() => {
    const handlePopState = () => setRoute(parseRoute(window.location.pathname))
    window.addEventListener('popstate', handlePopState)
    return () => window.removeEventListener('popstate', handlePopState)
  }, [])

  // query – np. '?kategoria=muzyka' (kafelek kategorii na stronie głównej)
  const navigate = (page: PageName, options: { replace?: boolean; query?: string } = {}) => {
    const next: Route = { page, authMode: 'login', returnTo: null }
    const path = pathOf(page) + (options.query ?? '')
    if (options.replace) window.history.replaceState(null, '', path)
    else if (window.location.pathname + window.location.search !== path) window.history.pushState(null, '', path)
    setRoute(next)
    setMobileMenu(false)
  }

  // „Zaloguj się” / „Załóż konto” – ta sama strona logowania, inna zakładka
  const openAuth = (authMode: AuthMode) => {
    const returnTo = shownPage === 'Logowanie' ? route.returnTo : shownPage
    window.history.pushState(null, '', pathOf('Logowanie', authMode))
    setRoute({ page: needsLogin ? route.page : 'Logowanie', authMode, returnTo })
  }

  // Zmiana zakładki na stronie logowania (bez nowego wpisu w historii)
  const changeAuthMode = (authMode: AuthMode) => {
    setRoute((current) => ({ ...current, authMode }))
  }

  // Po zalogowaniu: wracamy tam, skąd użytkownik przyszedł
  const handleAuthSuccess = () => {
    const target = route.page === 'Logowanie' ? (route.returnTo ?? 'Odkrywaj') : route.page
    navigate(target, { replace: true })
  }

  // Po wylogowaniu wracamy do widoku gościa (strona główna)
  const handleSignOut = () => {
    logout()
    navigate('Odkrywaj', { replace: true })
  }

  const renderPage = () => {
    // Chroniona strona, gdy stan logowania nie jest jeszcze znany
    if (isProtected(route.page) && !isAuthenticated && !needsLogin) {
      return (
        <div className="dashboard">
          {status === 'error' ? (
            <ErrorBox error={new ApiError(0, NETWORK_ERROR)} onRetry={retry} />
          ) : (
            <LoadingBox text={t('nav.checkingLogin')} />
          )}
        </div>
      )
    }

    switch (shownPage) {
      case 'Preferencje':
        return <PreferencesPage />

      case 'Grupy':
        return (
          <GroupsPage
            onFindForGroup={(optionId) =>
              navigate('Zaplanuj', { query: `?dla=${encodeURIComponent(optionId)}` })
            }
          />
        )

      case 'Mój plan':
        return <MyPlanPage />

      case 'Zapisane':
        return <SavedPage />

      case 'Ustawienia':
        return (
          <SettingsPage
            accessibility={a11y.settings.textSize !== 'normal'}
            setAccessibility={(on) => a11y.update('textSize', on ? 'large' : 'normal')}
          />
        )

      case 'Szukaj':
        return (
          <SearchPage
            key={window.location.search}
            onLogin={() => openAuth('login')}
            onRegister={() => openAuth('register')}
          />
        )

      case 'Moje konto':
        return <AccountPage onSignedOut={() => navigate('Odkrywaj', { replace: true })} />

      case 'Logowanie':
        return <AuthPage mode={route.authMode} onModeChange={changeAuthMode} onSuccess={handleAuthSuccess} />

      // Mapa: osobny widok mapy (MapView) dla gościa i zalogowanego – bez formularza planowania
      case 'Mapa':
        return (
          <GuestMapPage
            onHome={isAuthenticated ? undefined : () => navigate('Odkrywaj')}
            onLogin={() => openAuth('login')}
            onRegister={() => openAuth('register')}
          />
        )

      // Planowanie dnia: istniejący formularz z filtrami i dopasowaniem do profilu lub grupy.
      // ?dla=<id opcji> – np. grupa wybrana przyciskiem „Znajdź wydarzenia dla grupy”.
      case 'Mój dzień':
        return <MyDayPage onBrowse={() => navigate('Zaplanuj')} />

      case 'Zaplanuj':
        return (
          <PlanPage
            key={window.location.search}
            onEditProfile={() => navigate('Preferencje')}
            onLogin={() => openAuth('login')}
            onRegister={() => openAuth('register')}
          />
        )

      // Plan B: ten sam widok planowania, ale tylko wydarzenia indoor i osobna lista zapisanych.
      // key z wariantem – React nie przenosi stanu (filtrów, zapisów) między Planem dnia a Planem B.
      case 'Plan B':
        return (
          <DiscoverPage
            key={`planB${window.location.search}`}
            variant="planB"
            onEditProfile={() => navigate('Preferencje')}
            onLogin={() => openAuth('login')}
            onRegister={() => openAuth('register')}
          />
        )

      default:
        // Gość: prosta strona główna – Szukaj wydarzeń, Porozmawiaj z agentem, Mapa, Odkrywaj (kategorie)
        if (!isAuthenticated) {
          return (
            <HomePage
              onMap={() => navigate('Mapa')}
              onSearch={() => navigate('Szukaj')}
              onCategory={(category) => navigate('Szukaj', { query: `?kategoria=${encodeURIComponent(category)}` })}
            />
          )
        }
        // Zalogowany: Odkrywaj = lista wydarzeń dopasowanych do zapisanych zainteresowań
        return (
          <DiscoverFeedPage
            onEditPreferences={() => navigate('Preferencje')}
            onPlanDay={() => navigate('Zaplanuj')}
          />
        )
    }
  }

  return (
    <div className={`app ${isAuthenticated ? '' : 'guest'}`}>
      <a className="skip-link" href="#main-content">
        {t('nav.skipToContent')}
      </a>

      {/* Menu boczne tylko po zalogowaniu – gość ma prosty widok bez menu */}
      {isAuthenticated && me && (
        <Sidebar
          activePage={shownPage}
          setActivePage={navigate}
          mobileMenu={mobileMenu}
          setMobileMenu={setMobileMenu}
          userName={me.profile.displayName}
          onSignOut={handleSignOut}
        />
      )}

      <main className="main-content">
        <Topbar
          activePage={shownPage}
          accessibilityOpen={a11yOpen}
          onOpenAccessibility={() => setA11yOpen(true)}
          showAgentButton={isAuthenticated || shownPage !== 'Odkrywaj'}
          onOpenAgent={openVoiceAssistant}
          setMobileMenu={setMobileMenu}
          isGuest={!isAuthenticated}
          showAuthButtons={status === 'anonymous' || status === 'error'}
          onLogin={() => openAuth('login')}
          onRegister={() => openAuth('register')}
          onHome={() => navigate('Odkrywaj')}
        />

        <div id="main-content" tabIndex={-1} className="main-anchor">
          {renderPage()}
        </div>

        {/* Agent (czat tekstowy + głos, ElevenLabs) – panel otwierany przyciskami „Porozmawiaj z agentem” */}
        <VoiceAssistant />

        <AccessibilityPanel open={a11yOpen} onClose={() => setA11yOpen(false)} controls={a11y} />
      </main>
    </div>
  )
}

export default App
