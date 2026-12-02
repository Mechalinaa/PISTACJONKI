import { useState } from 'react'
import { UserRound, Users } from 'lucide-react'

import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'
import GroupsTab from '../features/groups/components/GroupsTab'
import { readPendingJoinCode } from '../features/groups/utils/inviteCode'

import '../features/profiles/profiles.css'
import '../features/groups/groups.css'

type Tab = 'groups' | 'people'

// Zakładka „Grupy” (tylko po zalogowaniu):
// - „Moje osoby” – bliscy bez konta (GET/POST/PUT/DELETE /api/me/dependents), każdy z własnymi preferencjami,
// - „Moje grupy” – grupy z osób i użytkowników dołączających kodem (/api/groups).
// Wspólne preferencje grupy liczy backend (POST /api/profiles/combined) – z nich korzysta Odkrywaj,
// a docelowo także asystent głosowy.
function GroupsPage() {
    const { status } = useAuth()
    const [pendingJoinCode, setPendingJoinCode] = useState(readPendingJoinCode)
    const [tab, setTab] = useState<Tab>('groups')

    return (
        <div className="dashboard">
            <section className="welcome-section profiles-welcome">
                <div>
                    <span className="eyebrow">
                        <Users size={15} />
                        GRUPY
                    </span>
                    <h1>Wspólne wyjścia</h1>
                    <p>
                        Dodaj osoby, z którymi chodzisz na wydarzenia, i połącz je w grupy – np. Rodzina albo
                        Znajomi z pracy. Odkrywaj dopasuje wydarzenia do całej grupy.
                    </p>
                </div>
            </section>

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
                            <Users size={16} />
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
                            <UserRound size={16} />
                            Moje osoby
                        </button>
                    </div>

                    <div role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`}>
                        {tab === 'groups' ? (
                            <GroupsTab
                                pendingJoinCode={pendingJoinCode}
                                onPendingJoinHandled={() => setPendingJoinCode(null)}
                            />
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
