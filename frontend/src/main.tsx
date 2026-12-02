import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './i18n' // język ustawiony przed pierwszym renderem (bez mignięcia PL)
import './index.css'
import App from './App.tsx'
import AuthProvider from './features/auth/AuthProvider'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AuthProvider>
      <App />
    </AuthProvider>
  </StrictMode>,
)
