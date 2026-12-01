import { Pencil } from 'lucide-react'

import type { CombinedProfile } from '../../profiles/types/profile'
import type { SearchProfileOption } from '../types/event'

type InterestPreviewProps = {
    profile: CombinedProfile | null // profil połączony z POST /api/profiles/combined; null = gość albo wczytywanie
    type: SearchProfileOption['type'] | null
    loading: boolean
    failed: boolean // nie udało się wczytać profilu
    isGuest: boolean
    onEditProfile: () => void
}

// Podgląd danych, z których korzysta tryb „Dopasuj do mnie”: zainteresowania (warunek konieczny),
// preferencje (kolejność) i potrzeby (sprawdzane, gdy dane wydarzenia na to pozwalają).
// Tylko do podglądu – edycja w profilu.
function InterestPreview({ profile, type, loading, failed, isGuest, onEditProfile }: InterestPreviewProps) {
    if (isGuest) {
        return (
            <div className="discover-interests">
                <div className="discover-interests-heading">
                    <div>
                        <strong>Twoje zainteresowania</strong>
                        <span>Po zalogowaniu dopasujemy wydarzenia do zainteresowań z Twojego profilu.</span>
                    </div>
                </div>
            </div>
        )
    }

    const isGroup = type === 'group'
    let subtitle = 'Z Twojego profilu – na ich podstawie działa „Dopasuj do mnie”'
    if (profile && isGroup) {
        subtitle = `Łączymy profile: ${profile.members.map((member) => member.displayName).join(', ')}`
    } else if (profile && type === 'dependent') {
        subtitle = `Z profilu: ${profile.members.map((member) => member.displayName).join(', ')}`
    }

    const needs = profile ? profile.needs.map((need) => need.name) : []

    return (
        <div className="discover-interests">
            <div className="discover-interests-heading">
                <div>
                    <strong>{isGroup ? 'Zainteresowania grupy' : 'Zainteresowania'}</strong>
                    <span>{subtitle}</span>
                </div>

                <button type="button" className="text-button" onClick={onEditProfile}>
                    <Pencil size={14} />
                    Edytuj profil
                </button>
            </div>

            {loading && <p className="discover-muted">Wczytuję profil…</p>}

            {!loading && failed && <p className="discover-muted">Nie udało się wczytać profilu.</p>}

            {!loading && !failed && profile && profile.interests.all.length === 0 && (
                <p className="discover-muted">
                    Brak zainteresowań w profilu – bez nich nie dopasujemy wydarzeń. Uzupełnij je, klikając „Edytuj
                    profil”.
                </p>
            )}

            {!loading && profile && profile.interests.all.length > 0 && (
                <div className="discover-chips">
                    {profile.interests.all.map((interest) => (
                        <span key={interest.code} className="discover-chip">
                            {interest.name}
                            {isGroup && ` · ${interest.count} os.`}
                        </span>
                    ))}
                </div>
            )}

            {!loading && profile && profile.preferences.length > 0 && (
                <p className="discover-muted">
                    Preferencje (wpływają na kolejność): {profile.preferences.map((p) => p.name).join(', ')}
                </p>
            )}

            {!loading && needs.length > 0 && <p className="discover-muted">Potrzeby: {needs.join(', ')}</p>}
        </div>
    )
}

export default InterestPreview
