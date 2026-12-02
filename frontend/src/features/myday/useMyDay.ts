import { useEffect, useSyncExternalStore } from 'react'

import { useAuth } from '../auth/useAuth'
import { onAgentDataChanged } from '../voice/agentSync'
import { getMyDayState, refreshMyDay, setMyDayUser, subscribeMyDay, toggleGoing } from './myDayStore'

// Stan „Mój dzień” zalogowanego użytkownika. Gość ma pustą listę (przycisk prowadzi do logowania).
export function useMyDay() {
    const { status, me } = useAuth()
    const userId = status === 'authenticated' && me ? me.id : null
    const state = useSyncExternalStore(subscribeMyDay, getMyDayState)

    useEffect(() => {
        setMyDayUser(userId)
    }, [userId])

    // Po zmianach zrobionych przez agenta (rozmowa trwa albo właśnie się skończyła) i po powrocie do karty
    useEffect(() => {
        const refresh = () => void refreshMyDay()
        const offAgent = onAgentDataChanged(refresh)
        const onVisible = () => {
            if (document.visibilityState === 'visible') refresh()
        }
        document.addEventListener('visibilitychange', onVisible)
        return () => {
            offAgent()
            document.removeEventListener('visibilitychange', onVisible)
        }
    }, [])

    return {
        isLoggedIn: userId !== null,
        state,
        isGoing: (eventId: string) => state.goingIds.has(eventId),
        isPending: (eventId: string) => state.pendingIds.has(eventId),
        toggleGoing,
        refresh: refreshMyDay,
    }
}
