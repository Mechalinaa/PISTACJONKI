import { useState } from 'react'
import { Sparkles, UserRound, Users } from 'lucide-react'

import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'
import GroupsTab from '../features/groups/components/GroupsTab'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'
import { useTranslation } from 'react-i18next'

import '../features/profiles/profiles.css'
import '../features/groups/groups.css'

type Tab = 'profiles' | 'groups'

// Strona „Profile i grupy” – tylko dla zalogowanych.
// Gościa App.tsx kieruje na stronę logowania, a po zalogowaniu z powrotem tutaj
// (także do dołączania z linku /join/KOD).
function ProfilesPage() {
    const { t } = useTranslation()
    const { status } = useAuth()
    const [pendingJoinCode, setPendingJoinCode] = useState(readPendingJoinCode)
    const [tab, setTab] = useState<Tab>(pendingJoinCode ? 'groups' : 'profiles')

    // Strona jest chroniona w App.tsx – tutaj użytkownik jest już zalogowany
    let content = null
    if (status === 'authenticated') {
        content = (
            <>
                <div className="ui-tabs profiles-page-tabs" role="tablist" aria-label={t('profilesPage.title')}>
                    <button
                        type="button"
                        role="tab"
                        id="tab-profiles"
                        aria-selected={tab === 'profiles'}
                        aria-controls="panel-profiles"
                        onClick={() => setTab('profiles')}
                    >
                        <UserRound size={16} />
                        {t('profilesPage.myProfiles')}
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
                        {t('groups.myGroups')}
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
                    <h1>{t('profilesPage.title')}</h1>
                    <p>
                        {t('profilesPage.intro')}
                    </p>
                </div>
            </section>

            {content}
        </div>
    )
}

export default ProfilesPage
