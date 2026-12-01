import { Users } from 'lucide-react'

import type { SearchProfile } from '../types/event'

type ProfileSelectorProps = {
    profiles: SearchProfile[]
    value: string
    onChange: (profileId: string) => void
}

// Pole „Dla kogo szukamy?” – mój profil albo jedna z moich grup
function ProfileSelector({ profiles, value, onChange }: ProfileSelectorProps) {
    const myProfiles = profiles.filter((profile) => profile.type === 'profile')
    const groups = profiles.filter((profile) => profile.type === 'group')

    return (
        <div className="form-field">
            <label htmlFor="profile">
                <Users size={16} />
                Dla kogo szukamy?
            </label>

            <select id="profile" value={value} onChange={(e) => onChange(e.target.value)}>
                {myProfiles.map((profile) => (
                    <option key={profile.id} value={profile.id}>
                        {profile.name}
                    </option>
                ))}

                {groups.length > 0 && (
                    <optgroup label="Moje grupy">
                        {groups.map((group) => (
                            <option key={group.id} value={group.id}>
                                {group.name} ({group.members.length} os.)
                            </option>
                        ))}
                    </optgroup>
                )}
            </select>
        </div>
    )
}

export default ProfileSelector
