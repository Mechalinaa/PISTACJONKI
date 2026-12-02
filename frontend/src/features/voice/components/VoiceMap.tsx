import { useMemo } from 'react'

import PlanMap from '../../../components/map/PlanMap'
import type { VoicePlan, VoiceSuggestedEvent } from '../types/voice'
import { useTranslation } from 'react-i18next'

// Mapa w panelu asystenta: plan z showPlanOnMap i wydarzenia z showEventsOnMap, odświeżane w trakcie rozmowy.
// Komponent jest zawsze zamontowany w tym samym miejscu – zmiana danych tylko przesuwa widok
// (bez przebudowy mapy) i niczego nie robi z sesją głosową. Lista planu i wydarzeń zostaje pod mapą.
function VoiceMap({ plan, suggested }: { plan: VoicePlan | null; suggested: VoiceSuggestedEvent[] }) {
    const { t } = useTranslation()
    const events = useMemo(() => suggested.filter((item) => item.hasLocation).map((item) => item.event), [suggested])
    const planHasPoints =
        plan !== null && (plan.start !== null || plan.stops.some((stop) => stop.lat !== null && stop.lng !== null))

    if (!planHasPoints && events.length === 0) return null

    return (
        <section className="voice-map" aria-label={t('voice.mapAria')}>
            <PlanMap plan={planHasPoints ? plan : null} events={events} className="gm-map--compact" />
        </section>
    )
}

export default VoiceMap
