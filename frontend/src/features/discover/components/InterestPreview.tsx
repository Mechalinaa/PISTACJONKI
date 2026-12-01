import { Pencil } from 'lucide-react'

import type { SearchProfile } from '../types/event'
import { getCategoryLabel, getProfileInterests } from '../utils/eventUtils'
import CategoryIcon from './CategoryIcon'

type InterestPreviewProps = {
    profile: SearchProfile
    onEditProfile: () => void
}

// Informacja: jakie zainteresowania bierzemy z profilu / grupy.
// Tylko do podglądu – nie trzeba ich tu wybierać ponownie.
function InterestPreview({ profile, onEditProfile }: InterestPreviewProps) {
    const interests = getProfileInterests(profile)
    const isGroup = profile.type === 'group'

    return (
        <div className="discover-interests">
            <div className="discover-interests-heading">
                <div>
                    <strong>{isGroup ? 'Zainteresowania grupy' : 'Twoje zainteresowania'}</strong>
                    <span>
                        {isGroup
                            ? `Łączymy zainteresowania: ${profile.members.map((m) => m.name).join(', ')}`
                            : 'Pobrane automatycznie z Twojego profilu'}
                    </span>
                </div>

                <button type="button" className="text-button" onClick={onEditProfile}>
                    <Pencil size={14} />
                    Edytuj profil
                </button>
            </div>

            {interests.length === 0 ? (
                <p className="discover-muted">
                    Profil nie ma jeszcze zainteresowań – pokażemy wszystkie wydarzenia.
                </p>
            ) : (
                <div className="discover-chips">
                    {interests.map((category) => (
                        <span key={category} className="discover-chip">
                            <CategoryIcon category={category} size={14} />
                            {getCategoryLabel(category)}
                        </span>
                    ))}
                </div>
            )}
        </div>
    )
}

export default InterestPreview
