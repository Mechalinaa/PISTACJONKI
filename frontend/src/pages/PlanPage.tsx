import { useCallback, useEffect, useState } from 'react'
import { Check, Mic, Pencil, Trash2 } from 'lucide-react'

import ConfirmDialog from '../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../components/LoadState'
import { toApiError } from '../services/apiClient'
import { deleteDayPlan, fetchDayPlan, updateDayPlan } from '../features/dayplans/dayPlanService'
import PlanTimeline from '../features/dayplans/components/PlanTimeline'
import type { DayPlan, DayPlanItemInput } from '../features/dayplans/dayPlanTypes'
import {
    findConflicts,
    formatCost,
    moveItem,
    removeItem,
    replaceItem,
    summarizeCost,
    toInputs,
} from '../features/dayplans/planEditing'
import { onAgentDataChanged } from '../features/voice/agentSync'
import { openVoiceAssistant } from '../features/voice/voiceEvents'
import DiscoverPage from './DiscoverPage'
import { useTranslation } from 'react-i18next'
import { localeTag } from '../i18n'
import { useDisplayTranslations } from '../i18n/useDisplayTranslations'
import '../features/dayplans/dayplans.css'

type PlanPageProps = {
    onEditProfile: () => void
    onLogin: () => void
    onRegister: () => void
}

function todayKey(): string {
    return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Warsaw' }).format(new Date())
}

function formatDate(date: string): string {
    return new Intl.DateTimeFormat(localeTag(), { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
        new Date(`${date}T00:00:00Z`)
    )
}

// „Zaplanuj”: plan całego dnia z agentem (rozmowa → backend szuka, układa i sprawdza) albo ręczne wyszukiwanie.
// ?dla=… (z „Grup”) otwiera od razu wyszukiwanie.
function PlanPage({ onEditProfile, onLogin, onRegister }: PlanPageProps) {
    const { t } = useTranslation()
    const [mode, setMode] = useState<'agent' | 'manual'>(() =>
        new URLSearchParams(window.location.search).has('dla') ? 'manual' : 'agent'
    )

    return (
        <div>
            <div className="plan-tabs" role="tablist" aria-label={t('planPage.modeAria')}>
                <button type="button" role="tab" aria-selected={mode === 'agent'} className={mode === 'agent' ? 'active' : ''} onClick={() => setMode('agent')}>
                    {t('planPage.withAgent')}
                </button>
                <button type="button" role="tab" aria-selected={mode === 'manual'} className={mode === 'manual' ? 'active' : ''} onClick={() => setMode('manual')}>
                    {t('planPage.searchEvents')}
                </button>
            </div>
            {mode === 'agent' ? (
                <AgentPlan />
            ) : (
                <DiscoverPage key={window.location.search} onEditProfile={onEditProfile} onLogin={onLogin} onRegister={onRegister} />
            )}
        </div>
    )
}

function AgentPlan() {
    const { t } = useTranslation()
    const [date, setDate] = useState(todayKey)
    const [plan, setPlan] = useState<DayPlan | null>(null)
    const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading')
    const [loadError, setLoadError] = useState<Error | null>(null)
    const [editing, setEditing] = useState<DayPlanItemInput[] | null>(null)
    const [saving, setSaving] = useState(false)
    const [message, setMessage] = useState<string | null>(null)
    const [problems, setProblems] = useState<string[]>([])
    const [confirmDelete, setConfirmDelete] = useState(false)

    const load = useCallback(
        async (quiet = false) => {
            if (!quiet) setStatus('loading')
            try {
                setPlan(await fetchDayPlan(date))
                setStatus('ready')
            } catch (error) {
                if (quiet) return
                setLoadError(error instanceof Error ? error : new Error(String(error)))
                setStatus('error')
            }
        },
        [date]
    )

    useEffect(() => {
        setEditing(null)
        setProblems([])
        setMessage(null)
        void load()
    }, [load])

    // Zmiany zrobione przez agenta w rozmowie (nie przerywamy edycji użytkownika)
    useEffect(() => onAgentDataChanged(() => {
        if (!editing) void load(true)
    }), [load, editing])

    const save = async (items: DayPlanItemInput[], accept: boolean) => {
        if (!plan) return
        setSaving(true)
        setProblems([])
        setMessage(null)
        try {
            const updated = await updateDayPlan(plan.id, items, accept ? 'ACCEPTED' : undefined)
            setPlan(updated)
            setEditing(null)
            setMessage(accept ? t('planPage.planSaved') : t('planPage.changesSaved'))
        } catch (error) {
            const apiError = toApiError(error)
            setProblems(apiError.fieldErrors.length ? apiError.fieldErrors : [t('planPage.saveFailed')])
        } finally {
            setSaving(false)
        }
    }

    const items = editing ?? (plan ? toInputs(plan.items) : [])
    // Podsumowanie planu (tekst z backendu) – tłumaczone tylko na ekranie; zapisujemy zawsze oryginał
    const display = useDisplayTranslations([plan?.summary])
    const conflicts = editing ? findConflicts(editing) : []
    const cost = formatCost(summarizeCost(items))

    let body
    if (status === 'loading') body = <LoadingBox text={t('planPage.loading')} />
    else if (status === 'error') body = <ErrorBox error={loadError ?? new Error('')} onRetry={() => void load()} />
    else if (!plan)
        body = (
            <div className="ui-card plan-empty">
                <p>{t('planPage.noPlan')}</p>
                <p className="muted">
                    {t('planPage.noPlanHint')}
                </p>
            </div>
        )
    else
        body = (
            <section className="ui-card plan-card" aria-label={t('planPage.planAria')}>
                <header className="plan-header">
                    <div>
                        <h2>{formatDate(plan.date)}</h2>
                        <p className="muted">
                            {plan.startTime.slice(0, 5)}–{plan.endTime.slice(0, 5)} · {t('guestPlan.summary', { count: plan.activityCount, cost })}
                        </p>
                    </div>
                    <span className={`plan-status ${plan.status === 'ACCEPTED' ? 'accepted' : ''}`}>
                        {plan.status === 'ACCEPTED' ? t('planPage.accepted') : t('planPage.draft')}
                    </span>
                </header>
                {plan.summary && <p>{display(plan.summary)}</p>}

                {editing ? (
                    <PlanTimeline
                        items={items}
                        onChange={(index, item) => setEditing(replaceItem(editing, index, item))}
                        onMove={(index, direction) => setEditing(moveItem(editing, index, direction))}
                        onRemove={(index) => setEditing(removeItem(editing, index))}
                    />
                ) : (
                    <PlanTimeline items={items} />
                )}

                {[...conflicts, ...problems].length > 0 && (
                    <ul className="ui-alert error" role="alert">
                        {[...conflicts, ...problems].map((p) => <li key={p}>{p}</li>)}
                    </ul>
                )}
                {message && <p className="ui-alert success" role="status">{message}</p>}

                <div className="plan-actions">
                    {editing ? (
                        <>
                            <button type="button" className="submit-button" disabled={saving || conflicts.length > 0 || editing.length === 0} onClick={() => void save(editing, false)}>
                                {t('common.saveChanges')}
                            </button>
                            <button type="button" className="ui-button-outline" onClick={() => { setEditing(null); setProblems([]) }}>{t('common.cancel')}</button>
                        </>
                    ) : (
                        <>
                            {plan.status === 'DRAFT' && (
                                <button type="button" className="submit-button" disabled={saving} onClick={() => void save(toInputs(plan.items), true)}>
                                    <Check size={16} /> {t('planPage.savePlan')}
                                </button>
                            )}
                            <button type="button" className="ui-button-outline" onClick={() => setEditing(toInputs(plan.items))}>
                                <Pencil size={16} /> {t('common.edit')}
                            </button>
                            <button type="button" className="ui-button-danger soft" onClick={() => setConfirmDelete(true)}>
                                <Trash2 size={16} /> {t('common.remove')}
                            </button>
                        </>
                    )}
                </div>
            </section>
        )

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <h1>{t('pages.plan')}</h1>
                    <p>{t('planPage.intro')}</p>
                </div>
            </section>

            <div className="plan-controls">
                <label>
                    {t('planPage.day')}
                    <input type="date" value={date} min={todayKey()} onChange={(e) => e.target.value && setDate(e.target.value)} />
                </label>
                <button type="button" className="submit-button" onClick={() => openVoiceAssistant({ planDate: date })}>
                    <Mic size={16} /> {t('planPage.planWithAgent')}
                </button>
            </div>

            {body}

            {confirmDelete && plan && (
                <ConfirmDialog
                    title={t('planPage.deleteTitle')}
                    confirmLabel={t('planPage.deleteConfirm')}
                    onClose={() => setConfirmDelete(false)}
                    onConfirm={async () => {
                        await deleteDayPlan(plan.id)
                        setPlan(null)
                        setConfirmDelete(false)
                    }}
                >
                    {t('planPage.deleteText', { date: formatDate(plan.date) })}
                </ConfirmDialog>
            )}
        </div>
    )
}

export default PlanPage
