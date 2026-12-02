import { useState } from 'react'
import { UserRound, Users } from 'lucide-react'

import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'
import GroupsTab from '../features/groups/components/GroupsTab'
import { groupOptionId } from '../features/discover/utils/profileMapping'

import '../features/profiles/profiles.css'
import '../features/groups/groups.css'

type Tab = 'groups' | 'people'

type GroupsPageProps = {
    // Otwiera „Zaplanuj swój dzień” z wybraną grupą (id opcji „Dla kogo”)
    onFindForGroup: (optionId: string) => void
}

// Zakładka „Grupy” (tylko po zalogowaniu):
// - „Moje osoby” – bliscy bez konta (GET/POST/PUT/DELETE /api/me/dependents), każdy z własnymi preferencjami,
// - „Moje grupy” – grupy z dodanych osób (/api/groups), bez dołączania kodem.
// „Znajdź wydarzenia dla grupy” korzysta z połączonego profilu grupy (POST /api/profiles/combined).
function GroupsPage({ onFindForGroup }: GroupsPageProps) {
    const { status } = useAuth()
    const [tab, setTab] = useState<Tab>('groups')

    return (
        <div className="dashboard">
            <h1 className="prefs-title">Grupy</h1>

            {status === 'authenticated' && (
                <>
                    <div className="ui-tabs profiles-page-tabs" role="tablist" aria-label="Grupy i osoby">
                        <button
                            type="button"
                            role="tab"
                            id="tab-groups"
                            aria-selected={tab === 'groups'}
                            aria-controls="panel-groups"
                            onClick={() => setTab('groups')}
                        >
                            <Users size={18} />
                            Moje grupy
                        </button>
                        <button
                            type="button"
                            role="tab"
                            id="tab-people"
                            aria-selected={tab === 'people'}
                            aria-controls="panel-people"
                            onClick={() => setTab('people')}
                        >
                            <UserRound size={18} />
                            Moje osoby
                        </button>
                    </div>

                    <div role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`}>
                        {tab === 'groups' ? (
                            <GroupsTab onFindForGroup={(groupId) => onFindForGroup(groupOptionId(groupId))} />
                        ) : (
                            <ProfilesTab section="dependents" />
                        )}
                    </div>
                </>
            )}
        </div>
    )
}

export default GroupsPage
