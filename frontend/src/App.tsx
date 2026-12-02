import { useEffect, useState } from 'react'

import Sidebar from './layout/Sidebar'
import Topbar from './layout/Topbar'

import DiscoverPage from './pages/DiscoverPage'
import PreferencesPage from './pages/PreferencesPage'
import GroupsPage from './pages/GroupsPage'
import MyPlanPage from './pages/MyPlanPage'
import SavedPage from './pages/SavedPage'
import SettingsPage from './pages/SettingsPage'
import AuthPage from './pages/AuthPage'
import AccountPage from './pages/AccountPage'
import VoiceAssistant from './features/voice/components/VoiceAssistant'

import { useAuth } from './features/auth/useAuth'
import { ErrorBox, LoadingBox } from './components/LoadState'
import { ApiError, NETWORK_ERROR } from './services/apiClient'
import { getInitialRoute, isProtected, parseRoute, pathOf } from './routes'
import type { AuthMode, PageName, Route } from './routes'

import './App.css'

// Tryb dostępności zapamiętujemy na tym urządzeniu (przycisk w górnym pasku)
const ACCESSIBILITY_KEY = 'smartapp.accessibility'

function App() {
  const { status, me, retry, logout } = useAuth()
  const [route, setRoute] = useState<Route>(getInitialRoute)
  const [accessibility, setAccessibility] = useState(() => localStorage.getItem(ACCESSIBILITY_KEY) === 'on')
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

  useEffect(() => {
    localStorage.setItem(ACCESSIBILITY_KEY, accessibility ? 'on' : 'off')
  }, [accessibility])

  // Przyciski „Wstecz” / „Dalej” w przeglądarce
  useEffect(() => {
    const handlePopState = () => setRoute(parseRoute(window.location.pathname))
    window.addEventListener('popstate', handlePopState)
    return () => window.removeEventListener('popstate', handlePopState)
  }, [])

  const navigate = (page: PageName, options: { replace?: boolean } = {}) => {
    const next: Route = { page, authMode: 'login', returnTo: null }
    const path = pathOf(page)
    if (options.replace) window.history.replaceState(null, '', path)
    else if (window.location.pathname !== path) window.history.pushState(null, '', path)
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
            <LoadingBox text="Sprawdzam logowanie…" />
          )}
        </div>
      )
    }

    switch (shownPage) {
      case 'Preferencje':
        return <PreferencesPage />

      case 'Grupy':
        return <GroupsPage />

      case 'Mój plan':
        return <MyPlanPage />

      case 'Zapisane':
        return <SavedPage />

      case 'Ustawienia':
        return <SettingsPage accessibility={accessibility} setAccessibility={setAccessibility} />

      case 'Moje konto':
        return <AccountPage onSignedOut={() => navigate('Odkrywaj', { replace: true })} />

      case 'Logowanie':
        return <AuthPage mode={route.authMode} onModeChange={changeAuthMode} onSuccess={handleAuthSuccess} />

      // Odkrywaj i Mapa to ten sam komponent w tym samym miejscu drzewa – React zachowuje jego stan,
      // więc kryteria wyszukiwania i pobrane wydarzenia są wspólne (bez ponownego pobierania).
      case 'Mapa':
      default:
        return (
          <DiscoverPage
            view={shownPage === 'Mapa' ? 'map' : 'list'}
            onEditProfile={() => navigate('Preferencje')}
            onLogin={() => openAuth('login')}
            onRegister={() => openAuth('register')}
          />
        )
    }
  }

  return (
    <div className={`app ${accessibility ? 'accessible' : ''} ${isAuthenticated ? '' : 'guest'}`}>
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
          accessibility={accessibility}
          setAccessibility={setAccessibility}
          setMobileMenu={setMobileMenu}
          isGuest={!isAuthenticated}
          showAuthButtons={status === 'anonymous' || status === 'error'}
          onLogin={() => openAuth('login')}
          onRegister={() => openAuth('register')}
          onHome={() => navigate('Odkrywaj')}
        />

        {renderPage()}

        {/* Asystent głosowy ElevenLabs – osobny przycisk na każdej stronie, dla gościa i zalogowanego */}
        <VoiceAssistant />
      </main>
    </div>
  )
}

export default App
