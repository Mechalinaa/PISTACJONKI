import { ArrowDown, ArrowUp, Trash2 } from 'lucide-react'

import { ITEM_TYPE_LABELS } from '../dayPlanTypes'
import type { DayPlanItemInput } from '../dayPlanTypes'
import { hhmm, lineLabel, parseRoute } from '../../transit/transitPlan'
import '../dayplans.css'
import '../../transit/transit.css'

// Kroki dojazdu komunikacją (punkt TRANSIT z trasą z OTP): godzina, linia / pieszo, skąd → dokąd
function TransitSteps({ item }: { item: DayPlanItemInput }) {
    const route = parseRoute(item.route)
    if (!route) return item.description ? <span className="muted">{item.description}</span> : null
    return (
        <ol className="transit-steps" aria-label={`Kroki: ${item.title}`}>
            {route.itinerary.legs
                .filter((leg) => !(leg.mode === 'WALK' && leg.durationMin === 0 && leg.distanceM < 30))
                .map((leg, i) => (
                    <li key={i}>
                        <span className={`line ${leg.mode === 'WALK' ? 'walk' : leg.mode.toLowerCase()}`}>
                            {leg.mode === 'WALK' ? 'pieszo' : (leg.line ?? lineLabel(leg))}
                        </span>
                        {hhmm(leg.start)}{' '}
                        {leg.mode === 'WALK'
                            ? `${leg.distanceM} m (${leg.durationMin} min) do: ${leg.toName}`
                            : `${lineLabel(leg)}${leg.headsign ? ` (kier. ${leg.headsign})` : ''}: ${leg.fromName} → ${leg.toName}, ${leg.durationMin} min`}
                        {leg.delayMin !== null && leg.delayMin > 0 && <strong> · opóźnienie {leg.delayMin} min</strong>}
                    </li>
                ))}
            <li className="muted">Na miejscu {hhmm(route.itinerary.arrival)} · przesiadki: {route.itinerary.transfers} · pieszo {route.itinerary.walkMin} min</li>
        </ol>
    )
}

type PlanTimelineProps = {
    items: DayPlanItemInput[]
    // Edycja godzin (zakładka „Zaplanuj”). Bez onChange godziny są tylko do odczytu.
    onChange?: (index: number, item: DayPlanItemInput) => void
    onMove?: (index: number, direction: -1 | 1) => void
    onRemove?: (index: number) => void
}

function timeLabel(item: DayPlanItemInput): string {
    if (!item.startTime) return 'Godzina: brak danych'
    return item.endTime ? `${item.startTime}–${item.endTime}` : item.startTime
}

function costLabel(item: DayPlanItemInput): string {
    if (item.estimatedCost === null) return item.type === 'EVENT' ? 'Cena: brak danych' : ''
    return item.estimatedCost === 0 ? 'Bezpłatnie' : `${item.estimatedCost} zł`
}

// Oś czasu planu dnia – wspólna dla zakładki „Zaplanuj” (zalogowany) i panelu planu gościa w rozmowie z agentem.
function PlanTimeline({ items, onChange, onMove, onRemove }: PlanTimelineProps) {
    return (
        <ol className="plan-timeline">
            {items.map((item, index) => (
                <li key={`${index}-${item.eventId ?? item.title}`} className={`plan-item type-${item.type.toLowerCase()}`}>
                    {onChange ? (
                        <span className="plan-times">
                            <input type="time" aria-label={`Początek: ${item.title}`} value={item.startTime}
                                onChange={(e) => onChange(index, { ...item, startTime: e.target.value })} />
                            <input type="time" aria-label={`Koniec: ${item.title}`} value={item.endTime}
                                onChange={(e) => onChange(index, { ...item, endTime: e.target.value })} />
                        </span>
                    ) : (
                        <span className="plan-times">{timeLabel(item)}</span>
                    )}
                    <div className="plan-item-main">
                        <span className="plan-type">{ITEM_TYPE_LABELS[item.type]}</span>
                        <strong>
                            {item.url ? <a href={item.url} target="_blank" rel="noreferrer">{item.title}</a> : item.title}
                        </strong>
                        {(item.location || item.address) && (
                            <span className="muted">{[item.location, item.address].filter(Boolean).join(', ')}</span>
                        )}
                        {item.type === 'TRANSIT' ? (
                            <TransitSteps item={item} />
                        ) : (
                            item.description && <span className="muted">{item.description}</span>
                        )}
                        {costLabel(item) && <span className="muted">{costLabel(item)}</span>}
                    </div>
                    {(onMove || onRemove) && (
                        <span className="plan-item-actions">
                            {onMove && (
                                <>
                                    <button type="button" aria-label={`Wyżej: ${item.title}`} disabled={index === 0} onClick={() => onMove(index, -1)}><ArrowUp size={16} /></button>
                                    <button type="button" aria-label={`Niżej: ${item.title}`} disabled={index === items.length - 1} onClick={() => onMove(index, 1)}><ArrowDown size={16} /></button>
                                </>
                            )}
                            {onRemove && (
                                <button type="button" aria-label={`Usuń: ${item.title}`} onClick={() => onRemove(index)}><Trash2 size={16} /></button>
                            )}
                        </span>
                    )}
                </li>
            ))}
        </ol>
    )
}

export default PlanTimeline
