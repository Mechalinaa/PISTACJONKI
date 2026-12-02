import { useCallback } from 'react'

import { useApiData } from '../../../hooks/useApiData'
import { useAuth } from '../../auth/useAuth'
import { fetchGroups } from '../../groups/services/groupsService'
import { fetchCombinedProfile, fetchDependents } from '../../profiles/services/profilesService'
import type { CombinedProfile } from '../../profiles/types/profile'
import type { SearchProfileOption } from '../types/event'
import { SELF_OPTION_ID, dependentOptionId, groupOptionId, parseOptionId } from '../utils/profileMapping'
import { t, useLanguage } from '../../../i18n'

// Lista „Dla kogo szukamy?” z prawdziwego konta: mój profil, moi podopieczni, moje grupy.
// Gość nie ma żadnych opcji (nie podstawiamy przykładowych profili).
export function useSearchProfileOptions() {
    const { status, me } = useAuth()
    const userKey = status === 'authenticated' && me ? me.id : null

    const dependents = useApiData(userKey ? `discover-dependents:${userKey}` : null, fetchDependents)
    const groups = useApiData(userKey ? `discover-groups:${userKey}` : null, fetchGroups)

    const options: SearchProfileOption[] = userKey
        ? [
              { id: SELF_OPTION_ID, type: 'profile', label: t('profiles.myProfile') },
              ...(dependents.data ?? []).map((dependent) => ({
                  id: dependentOptionId(dependent.id),
                  type: 'dependent' as const,
                  label: dependent.displayName,
              })),
              ...(groups.data ?? []).map((group) => ({
                  id: groupOptionId(group.id),
                  type: 'group' as const,
                  label: `${group.name} (${group.memberCount} os.)`,
              })),
          ]
        : []

    return {
        options,
        loading: dependents.loading || groups.loading,
        error: dependents.error ?? groups.error, // błąd list nie blokuje – „Mój profil” jest zawsze dostępny
    }
}

// Dane do rekomendacji dla wybranej opcji: POST /api/profiles/combined.
// Zawiera zainteresowania (z eventMapping i liczbą osób), potrzeby (także ukryte przed grupą,
// bez przypisania do osób), preferencje, języki i wiek – wszystko z prawdziwego konta.
// optionId === null → brak profilu (gość).
export function useRecommendationProfile(optionId: string | null) {
    const { me } = useAuth()
    const ownProfileId = me?.profile.id ?? null
    // Nazwy zainteresowań/potrzeb w języku interfejsu – zmiana języka pobiera profil ponownie (klucz)
    const language = useLanguage()

    const load = useCallback((): Promise<CombinedProfile> => {
        const option = optionId ? parseOptionId(optionId) : null
        if (option?.type === 'group') return fetchCombinedProfile({ groupId: option.id }, language)
        if (option?.type === 'dependent') return fetchCombinedProfile({ profileIds: [option.id] }, language)
        return fetchCombinedProfile({ profileIds: ownProfileId ? [ownProfileId] : [] }, language)
    }, [optionId, ownProfileId, language])

    const parsed = optionId ? parseOptionId(optionId) : null
    const key = parsed && ownProfileId ? `discover-combined:${optionId}:${ownProfileId}:${language}` : null
    const combined = useApiData(key, load)

    return {
        profile: combined.data,
        type: parsed?.type ?? null,
        loading: combined.loading,
        error: combined.error,
        reload: combined.reload,
    }
}
