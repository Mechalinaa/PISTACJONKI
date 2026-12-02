import { ArrowDown, ArrowUp, Trash2 } from 'lucide-react'

import type { DayPlanItemInput } from '../dayPlanTypes'
import { useTranslation } from 'react-i18next'
import { i18n } from '../../../i18n'
import { useDisplayTranslations } from '../../../i18n/useDisplayTranslations'
import '../dayplans.css'

type PlanTimelineProps = {
    items: DayPlanItemInput[]
    // Edycja godzin (zakładka „Zaplanuj”). Bez onChange godziny są tylko do odczytu.
    onChange?: (index: number, item: DayPlanItemInput) => void
    onMove?: (index: number, direction: -1 | 1) => void
    onRemove?: (index: number) => void
}

function timeLabel(item: DayPlanItemInput): string {
    if (!item.startTime) return i18n.t('plan.timeUnknown')
    return item.endTime ? `${item.startTime}–${item.endTime}` : item.startTime
}

function costLabel(item: DayPlanItemInput): string {
    if (item.estimatedCost === null) return item.type === 'EVENT' ? i18n.t('plan.priceUnknown') : ''
    return item.estimatedCost === 0 ? i18n.t('plan.freeCapital') : i18n.t('common.price', { amount: item.estimatedCost })
}

// Oś czasu planu dnia – wspólna dla zakładki „Zaplanuj” (zalogowany) i panelu planu gościa w rozmowie z agentem.
function PlanTimeline({ items, onChange, onMove, onRemove }: PlanTimelineProps) {
    const { t } = useTranslation()
    // Teksty wygenerowane przez backend po polsku (posiłki, przerwy, uzasadnienia) – tłumaczymy tylko na ekranie.
    // Tytuły wydarzeń to nazwy własne – zostają w oryginale.
    const display = useDisplayTranslations(
        items.flatMap((item) => [item.description, item.type === 'EVENT' ? null : item.title])
    )
    return (
        <ol className="plan-timeline">
            {items.map((item, index) => (
                <li key={`${index}-${item.eventId ?? item.title}`} className={`plan-item type-${item.type.toLowerCase()}`}>
                    {onChange ? (
                        <span className="plan-times">
                            <input type="time" aria-label={t('plan.aria.start', { title: item.title })} value={item.startTime}
                                onChange={(e) => onChange(index, { ...item, startTime: e.target.value })} />
                            <input type="time" aria-label={t('plan.aria.end', { title: item.title })} value={item.endTime}
                                onChange={(e) => onChange(index, { ...item, endTime: e.target.value })} />
                        </span>
                    ) : (
                        <span className="plan-times">{timeLabel(item)}</span>
                    )}
                    <div className="plan-item-main">
                        <span className="plan-type">{t(`plan.itemTypes.${item.type}`)}</span>
                        <strong>
                            {item.url ? <a href={item.url} target="_blank" rel="noreferrer">{item.title}</a> : item.type === 'EVENT' ? item.title : display(item.title)}
                        </strong>
                        {(item.location || item.address) && (
                            <span className="muted">{[item.location, item.address].filter(Boolean).join(', ')}</span>
                        )}
                        {item.description && <span className="muted">{display(item.description)}</span>}
                        <span className="muted">{costLabel(item)}</span>
                    </div>
                    {(onMove || onRemove) && (
                        <span className="plan-item-actions">
                            {onMove && (
                                <>
                                    <button type="button" aria-label={t('plan.aria.up', { title: item.title })} disabled={index === 0} onClick={() => onMove(index, -1)}><ArrowUp size={16} /></button>
                                    <button type="button" aria-label={t('plan.aria.down', { title: item.title })} disabled={index === items.length - 1} onClick={() => onMove(index, 1)}><ArrowDown size={16} /></button>
                                </>
                            )}
                            {onRemove && (
                                <button type="button" aria-label={t('plan.aria.remove', { title: item.title })} onClick={() => onRemove(index)}><Trash2 size={16} /></button>
                            )}
                        </span>
                    )}
                </li>
            ))}
        </ol>
    )
}

export default PlanTimeline
