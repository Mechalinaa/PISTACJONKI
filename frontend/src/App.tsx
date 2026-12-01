
import { useState } from 'react'

import Sidebar from './layout/Sidebar'
import Topbar from './layout/Topbar'

import DiscoverPage from './pages/DiscoverPage'
import MyPlanPage from './pages/MyPlanPage'
import ProfilesPage from './pages/ProfilesPage'
import SavedPage from './pages/SavedPage'
import SettingsPage from './pages/SettingsPage'

import './App.css'

function App() {
  const [activePage, setActivePage] = useState('Odkrywaj')
  const [accessibility, setAccessibility] = useState(false)
  const [mobileMenu, setMobileMenu] = useState(false)

  // Wybór strony na podstawie aktywnej zakładki
  const renderPage = () => {
    switch (activePage) {
      case 'Odkrywaj':
        return <DiscoverPage onEditProfile={() => setActivePage('Profile i grupy')} />

      case 'Mój plan':
        return <MyPlanPage />

      case 'Zapisane':
        return <SavedPage />

      case 'Profile i grupy':
        return <ProfilesPage />

      case 'Ustawienia':
        return <SettingsPage />

      default:
        return <DiscoverPage />
    }
  }

  return (
      <div className={`app ${accessibility ? 'accessible' : ''}`}>

        <Sidebar
            activePage={activePage}
            setActivePage={setActivePage}
            mobileMenu={mobileMenu}
            setMobileMenu={setMobileMenu}
        />

        <main className="main-content">

          <Topbar
              activePage={activePage}
              accessibility={accessibility}
              setAccessibility={setAccessibility}
              setMobileMenu={setMobileMenu}
          />

          {renderPage()}

        </main>
      </div>
  )
}

export default App
