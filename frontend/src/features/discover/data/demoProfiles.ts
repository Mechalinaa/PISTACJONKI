import type { SearchProfile } from '../types/event'

// DANE DEMONSTRACYJNE.
// Moduł „Profile i grupy” nie jest jeszcze zintegrowany, więc profil
// i grupy są tu wpisane na stałe. Po integracji zastąp tę listę danymi z profili.

export const MY_PROFILE_ID = 'me'

export const DEMO_PROFILES: SearchProfile[] = [
    {
        id: MY_PROFILE_ID,
        type: 'profile',
        name: 'Mój profil',
        members: [{ name: 'Ty', interests: ['warsztaty', 'muzyka', 'wystawa', 'spotkanie'] }],
    },
    {
        id: 'group-family',
        type: 'group',
        name: 'Rodzina',
        members: [
            { name: 'Ty', interests: ['warsztaty', 'muzyka', 'wystawa', 'spotkanie'] },
            { name: 'Babcia Krystyna', interests: ['teatr', 'literatura', 'spotkanie'] },
            { name: 'Kuba', interests: ['film', 'warsztaty', 'sport'] },
        ],
    },
    {
        id: 'group-friends',
        type: 'group',
        name: 'Znajomi ze studiów',
        members: [
            { name: 'Ty', interests: ['warsztaty', 'muzyka', 'wystawa', 'spotkanie'] },
            { name: 'Ola', interests: ['muzyka', 'taniec', 'film'] },
            { name: 'Marek', interests: ['sport', 'spacer', 'nauka'] },
        ],
    },
]
