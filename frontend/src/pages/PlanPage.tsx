import { useCallback, useEffect, useState } from 'react'
import { ArrowDown, ArrowUp, Check, Mic, Pencil, Trash2 } from 'lucide-react'

import ConfirmDialog from '../components/ConfirmDialog'
import { ErrorBox, LoadingBox } from '../components/LoadState'
import { toApiError } from '../services/apiClient'
import { deleteDayPlan, fetchDayPlan, updateDayPlan } from '../features/dayplans/dayPlanService'
import { ITEM_TYPE_LABELS } from '../features/dayplans/dayPlanTypes'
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
    return new Intl.DateTimeFormat('pl-PL', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
        new Date(`${date}T00:00:00Z`)
    )
}

// „Zaplanuj”: plan całego dnia z agentem (rozmowa → backend szuka, układa i sprawdza) albo ręczne wyszukiwanie.
// ?dla=… (z „Grup”) otwiera od razu wyszukiwanie.
function PlanPage({ onEditProfile, onLogin, onRegister }: PlanPageProps) {
    const [mode, setMode] = useState<'agent' | 'manual'>(() =>
        new URLSearchParams(window.location.search).has('dla') ? 'manual' : 'agent'
    )

    return (
        <div>
            <div className="plan-tabs" role="tablist" aria-label="Sposób planowania">
                <button type="button" role="tab" aria-selected={mode === 'agent'} className={mode === 'agent' ? 'active' : ''} onClick={() => setMode('agent')}>
                    Plan dnia z agentem
                </button>
                <button type="button" role="tab" aria-selected={mode === 'manual'} className={mode === 'manual' ? 'active' : ''} onClick={() => setMode('manual')}>
                    Wyszukaj wydarzenia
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
            setMessage(accept ? 'Plan zapisany.' : 'Zmiany zapisane.')
        } catch (error) {
            const apiError = toApiError(error)
            setProblems(apiError.fieldErrors.length ? apiError.fieldErrors : ['Nie udało się zapisać planu. Spróbuj ponownie.'])
        } finally {
            setSaving(false)
        }
    }

    const items = editing ?? (plan ? toInputs(plan.items) : [])
    const conflicts = editing ? findConflicts(editing) : []
    const cost = formatCost(summarizeCost(items))

    let body
    if (status === 'loading') body = <LoadingBox text="Wczytuję plan…" />
    else if (status === 'error') body = <ErrorBox error={loadError ?? new Error('')} onRetry={() => void load()} />
    else if (!plan)
        body = (
            <div className="ui-card plan-empty">
                <p>Nie masz planu na ten dzień.</p>
                <p className="muted">
                    Agent zapyta o godziny, budżet i towarzystwo, a potem ułoży plan z prawdziwych wydarzeń – z posiłkami i
                    przerwami. Twoje zapisane preferencje uwzględni automatycznie.
                </p>
            </div>
        )
    else
        body = (
            <section className="ui-card plan-card" aria-label="Plan dnia">
                <header className="plan-header">
                    <div>
                        <h2>{formatDate(plan.date)}</h2>
                        <p className="muted">
                            {plan.startTime.slice(0, 5)}–{plan.endTime.slice(0, 5)} · aktywności: {plan.activityCount} · koszt: {cost}
                        </p>
                    </div>
                    <span className={`plan-status ${plan.status === 'ACCEPTED' ? 'accepted' : ''}`}>
                        {plan.status === 'ACCEPTED' ? 'Zapisany' : 'Propozycja'}
                    </span>
                </header>
                {plan.summary && <p>{plan.summary}</p>}

                <ol className="plan-timeline">
                    {items.map((item, index) => (
                        <li key={`${index}-${item.title}`} className={`plan-item type-${item.type.toLowerCase()}`}>
                            {editing ? (
                                <span className="plan-times">
                                    <input type="time" aria-label={`Początek: ${item.title}`} value={item.startTime}
                                        onChange={(e) => setEditing(replaceItem(editing, index, { ...item, startTime: e.target.value }))} />
                                    <input type="time" aria-label={`Koniec: ${item.title}`} value={item.endTime}
                                        onChange={(e) => setEditing(replaceItem(editing, index, { ...item, endTime: e.target.value }))} />
                                </span>
                            ) : (
                                <span className="plan-times">{item.startTime}–{item.endTime}</span>
                            )}
                            <div className="plan-item-main">
                                <span className="plan-type">{ITEM_TYPE_LABELS[item.type]}</span>
                                <strong>
                                    {item.url ? <a href={item.url} target="_blank" rel="noreferrer">{item.title}</a> : item.title}
                                </strong>
                                {(item.location || item.address) && (
                                    <span className="muted">{[item.location, item.address].filter(Boolean).join(', ')}</span>
                                )}
                                {item.description && <span className="muted">{item.description}</span>}
                                <span className="muted">
                                    {item.estimatedCost === null ? (item.type === 'EVENT' ? 'Cena: brak danych' : '') : item.estimatedCost === 0 ? 'Bezpłatnie' : `${item.estimatedCost} zł`}
                                </span>
                            </div>
                            {editing && (
                                <span className="plan-item-actions">
                                    <button type="button" aria-label={`Wyżej: ${item.title}`} disabled={index === 0} onClick={() => setEditing(moveItem(editing, index, -1))}><ArrowUp size={16} /></button>
                                    <button type="button" aria-label={`Niżej: ${item.title}`} disabled={index === editing.length - 1} onClick={() => setEditing(moveItem(editing, index, 1))}><ArrowDown size={16} /></button>
                                    <button type="button" aria-label={`Usuń: ${item.title}`} onClick={() => setEditing(removeItem(editing, index))}><Trash2 size={16} /></button>
                                </span>
                            )}
                        </li>
                    ))}
                </ol>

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
                                Zapisz zmiany
                            </button>
                            <button type="button" className="ui-button-outline" onClick={() => { setEditing(null); setProblems([]) }}>Anuluj</button>
                        </>
                    ) : (
                        <>
                            {plan.status === 'DRAFT' && (
                                <button type="button" className="submit-button" disabled={saving} onClick={() => void save(toInputs(plan.items), true)}>
                                    <Check size={16} /> Zapisz plan
                                </button>
                            )}
                            <button type="button" className="ui-button-outline" onClick={() => setEditing(toInputs(plan.items))}>
                                <Pencil size={16} /> Edytuj
                            </button>
                            <button type="button" className="ui-button-danger soft" onClick={() => setConfirmDelete(true)}>
                                <Trash2 size={16} /> Usuń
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
                    <h1>Zaplanuj</h1>
                    <p>Wybierz dzień i porozmawiaj z agentem – ułoży plan z wydarzeń, które naprawdę się odbywają.</p>
                </div>
            </section>

            <div className="plan-controls">
                <label>
                    Dzień
                    <input type="date" value={date} min={todayKey()} onChange={(e) => e.target.value && setDate(e.target.value)} />
                </label>
                <button type="button" className="submit-button" onClick={() => openVoiceAssistant({ planDate: date })}>
                    <Mic size={16} /> Zaplanuj z agentem
                </button>
            </div>

            {body}

            {confirmDelete && plan && (
                <ConfirmDialog
                    title="Usunąć plan?"
                    confirmLabel="Usuń plan"
                    onClose={() => setConfirmDelete(false)}
                    onConfirm={async () => {
                        await deleteDayPlan(plan.id)
                        setPlan(null)
                        setConfirmDelete(false)
                    }}
                >
                    Plan na {formatDate(plan.date)} zostanie usunięty. Wydarzenia w „Mój dzień” zostają.
                </ConfirmDialog>
            )}
        </div>
    )
}

export default PlanPage
