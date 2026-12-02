import { useState } from 'react'
import { Sparkles, UserRound, Users } from 'lucide-react'

import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'
import GroupsTab from '../features/groups/components/GroupsTab'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'

import '../features/profiles/profiles.css'
import '../features/groups/groups.css'

type Tab = 'profiles' | 'groups'

// Strona „Profile i grupy” – tylko dla zalogowanych.
// Gościa App.tsx kieruje na stronę logowania, a po zalogowaniu z powrotem tutaj
// (także do dołączania z linku /join/KOD).
function ProfilesPage() {
    const { status } = useAuth()
    const [pendingJoinCode, setPendingJoinCode] = useState(readPendingJoinCode)
    const [tab, setTab] = useState<Tab>(pendingJoinCode ? 'groups' : 'profiles')

    // Strona jest chroniona w App.tsx – tutaj użytkownik jest już zalogowany
    let content = null
    if (status === 'authenticated') {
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
                        GDAŃSKSIĘDZIEJE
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
