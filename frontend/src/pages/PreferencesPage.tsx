import { useAuth } from '../features/auth/useAuth'
import PreferencesEditor from '../features/profiles/components/PreferencesEditor'

import '../features/profiles/profiles.css'
import './search.css'
import './preferences.css'

// Zakładka „Preferencje” (tylko po zalogowaniu): zainteresowania i filtry zapisane w profilu
// (GET/PUT /api/me/profile). Edycja w miejscu, przyciski „Zapisz zmiany” i „Wyczyść preferencje”.
function PreferencesPage() {
    const { status } = useAuth()

    return (
        <div className="dashboard prefs-page">
            <h1 className="prefs-title">Twoje preferencje</h1>
            {status === 'authenticated' && <PreferencesEditor />}
        </div>
    )
}

export default PreferencesPage
