import { Users } from 'lucide-react'

import type { SearchProfileOption } from '../types/event'

type ProfileSelectorProps = {
    options: SearchProfileOption[] // z prawdziwego konta: mój profil, podopieczni, grupy
    value: string
    onChange: (optionId: string) => void
    isGuest: boolean
    loading: boolean // trwa wczytywanie podopiecznych i grup
    onLogin: () => void
}

// Pole „Dla kogo szukamy?”. Gość nie ma profilu – nie podstawiamy przykładowych danych.
function ProfileSelector({ options, value, onChange, isGuest, loading, onLogin }: ProfileSelectorProps) {
    const own = options.filter((option) => option.type === 'profile')
    const dependents = options.filter((option) => option.type === 'dependent')
    const groups = options.filter((option) => option.type === 'group')

    return (
        <div className="form-field">
            <label htmlFor="profile">
                <Users size={16} />
                Dla kogo szukamy?
            </label>

            {isGuest ? (
                <p className="discover-guest-field">
                    <button type="button" className="text-button" onClick={onLogin}>
                        Zaloguj się
                    </button>
                    , aby dopasować wyniki do siebie, bliskich lub grupy.
                </p>
            ) : (
                <select id="profile" value={value} onChange={(e) => onChange(e.target.value)}>
                    {own.map((option) => (
                        <option key={option.id} value={option.id}>
                            {option.label}
                        </option>
                    ))}

                    {dependents.length > 0 && (
                        <optgroup label="Podopieczni">
                            {dependents.map((option) => (
                                <option key={option.id} value={option.id}>
                                    {option.label}
                                </option>
                            ))}
                        </optgroup>
                    )}

                    {groups.length > 0 && (
                        <optgroup label="Moje grupy">
                            {groups.map((option) => (
                                <option key={option.id} value={option.id}>
                                    {option.label}
                                </option>
                            ))}
                        </optgroup>
                    )}

                    {loading && <option disabled>Wczytuję podopiecznych i grupy…</option>}
                </select>
            )}
        </div>
    )
}

export default ProfileSelector
