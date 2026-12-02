import { useEffect, useRef, useState } from 'react'

import { GOOGLE_CLIENT_ID } from '../../../services/apiConfig'
import { useTranslation } from 'react-i18next'
import { getLanguage } from '../../../i18n'

type GoogleSignInButtonProps = {
    onCredential: (idToken: string) => void
}

const SCRIPT_URL = 'https://accounts.google.com/gsi/client'
let scriptPromise: Promise<void> | null = null

// Skrypt Google ładujemy tylko raz i tylko wtedy, gdy jest skonfigurowany Client ID
function loadGoogleScript(): Promise<void> {
    if (!scriptPromise) {
        scriptPromise = new Promise((resolve, reject) => {
            const script = document.createElement('script')
            script.src = SCRIPT_URL
            script.async = true
            script.onload = () => resolve()
            script.onerror = () => {
                scriptPromise = null
                reject(new Error('Google script failed'))
            }
            document.head.appendChild(script)
        })
    }
    return scriptPromise
}

// Przycisk „Zaloguj przez Google” (Google Identity Services).
// Wymaga VITE_GOOGLE_CLIENT_ID – bez niego komponent nic nie renderuje.
function GoogleSignInButton({ onCredential }: GoogleSignInButtonProps) {
    const { t } = useTranslation()
    const containerRef = useRef<HTMLDivElement>(null)
    const callbackRef = useRef(onCredential)
    const [failed, setFailed] = useState(false)

    useEffect(() => {
        callbackRef.current = onCredential
    }, [onCredential])

    useEffect(() => {
        if (!GOOGLE_CLIENT_ID) return
        let cancelled = false

        loadGoogleScript()
            .then(() => {
                const google = window.google
                if (cancelled || !google || !containerRef.current) return
                google.accounts.id.initialize({
                    client_id: GOOGLE_CLIENT_ID,
                    callback: ({ credential }) => callbackRef.current(credential),
                })
                google.accounts.id.renderButton(containerRef.current, {
                    theme: 'outline',
                    size: 'large',
                    shape: 'pill',
                    text: 'continue_with',
                    locale: getLanguage(),
                })
            })
            .catch(() => {
                if (!cancelled) setFailed(true)
            })

        return () => {
            cancelled = true
        }
    }, [])

    if (!GOOGLE_CLIENT_ID) return null

    if (failed) {
        return <p className="auth-muted">{t('auth.googleUnavailable')}</p>
    }

    return <div className="auth-google" ref={containerRef} />
}

export default GoogleSignInButton
