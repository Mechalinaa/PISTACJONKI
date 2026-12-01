import { useState } from 'react'
import { PlugZap, Sparkles, UserRound, Users } from 'lucide-react'

import AuthPanel from '../features/auth/components/AuthPanel'
import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'
import GroupsTab from '../features/groups/components/GroupsTab'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'
import { ErrorBox, LoadingBox } from '../components/LoadState'
import { ApiError, NETWORK_ERROR } from '../services/apiClient'
import { IS_BACKEND_CONFIGURED } from '../services/apiConfig'

import '../features/profiles/profiles.css'
import '../features/groups/groups.css'

type Tab = 'profiles' | 'groups'

// Strona „Profile i grupy”. Wymaga konta – bez logowania pokazuje ekran logowania,
// a po zalogowaniu wraca dokładnie tutaj (także do dołączania z linku /join/KOD).
function ProfilesPage() {
    const { status, retry } = useAuth()
    const [pendingJoinCode, setPendingJoinCode] = useState(readPendingJoinCode)
    const [tab, setTab] = useState<Tab>(pendingJoinCode ? 'groups' : 'profiles')

    let content
    if (!IS_BACKEND_CONFIGURED) {
        content = (
            <div className="ui-empty">
                <div className="empty-icon">
                    <PlugZap size={24} />
                </div>
                <h3>Ten moduł wymaga połączenia z serwerem</h3>
                <p>
                    Konta, profile i grupy są zapisywane na serwerze SmartApp. Ustaw adres serwera
                    (VITE_API_URL w pliku frontend/.env.local) i uruchom aplikację ponownie. Moduł Odkrywaj
                    działa także bez tego.
                </p>
            </div>
        )
    } else if (status === 'loading') {
        content = <LoadingBox text="Sprawdzam logowanie…" />
    } else if (status === 'error') {
        content = <ErrorBox error={new ApiError(0, NETWORK_ERROR)} onRetry={retry} />
    } else if (status === 'anonymous') {
        content = <AuthPanel pendingJoinCode={pendingJoinCode} />
    } else {
        content = (
            <>
                <div className="ui-tabs profiles-page-tabs" role="tablist" aria-label="Profile i grupy">
                    <button
                        type="button"
                        role="tab"
                        id="tab-profiles"
                        aria-selected={tab === 'profiles'}
                        aria-controls="panel-profiles"
                        onClick={() => setTab('profiles')}
                    >
                        <UserRound size={16} />
                        Moje profile
                    </button>
                    <button
                        type="button"
                        role="tab"
                        id="tab-groups"
                        aria-selected={tab === 'groups'}
                        aria-controls="panel-groups"
                        onClick={() => setTab('groups')}
                    >
                        <Users size={16} />
                        Moje grupy
                    </button>
                </div>

                <div role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`}>
                    {tab === 'profiles' ? (
                        <ProfilesTab />
                    ) : (
                        <GroupsTab
                            pendingJoinCode={pendingJoinCode}
                            onPendingJoinHandled={() => setPendingJoinCode(null)}
                        />
                    )}
                </div>
            </>
        )
    }

    return (
        <div className="dashboard">
            <section className="welcome-section profiles-welcome">
                <div>
                    <span className="eyebrow">
                        <Sparkles size={15} />
                        SMARTAPP
                    </span>
                    <h1>Profile i grupy</h1>
                    <p>
                        Zarządzaj swoimi profilami i twórz grupy, aby wspólnie odkrywać wydarzenia.
                    </p>
                </div>
            </section>

            {content}
        </div>
    )
}

export default ProfilesPage
