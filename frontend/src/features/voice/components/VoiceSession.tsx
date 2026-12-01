import { useEffect, useRef } from 'react'
import { ConversationProvider } from '@elevenlabs/react'
import { AudioLines, CircleAlert, Info, Loader2, MapPin, Mic, MicOff, PhoneOff, X } from 'lucide-react'

import { useVoiceAgent } from '../hooks/useVoiceAgent'
import VoiceMap from './VoiceMap'
import type { VoiceAgent } from '../hooks/useVoiceAgent'
import type { VoicePhase, VoicePlan, VoiceSuggestedEvent } from '../types/voice'
import { formatEventDate, formatEventTime } from '../../discover/utils/eventUtils'

// Style ładuje lekki VoiceAssistant (przycisk jest widoczny, zanim wczytamy SDK)

const PHASE_LABELS: Record<VoicePhase, string> = {
    idle: 'Gotowy do rozmowy',
    'requesting-mic': 'Czekam na zgodę na mikrofon…',
    preparing: 'Przygotowuję połączenie…',
    connecting: 'Łączę z asystentem…',
    listening: 'Słucham…',
    speaking: 'Asystent mówi…',
}

// Koło reagujące na głośność: mówi agent → poziom wyjścia, słucha → poziom mikrofonu.
// Odczyt co klatkę idzie prosto do zmiennej CSS (bez ponownego renderu Reacta).
function VoiceOrb({ agent }: { agent: VoiceAgent }) {
    const orbRef = useRef<HTMLDivElement>(null)
    const { phase, isMuted, getInputVolume, getOutputVolume } = agent
    const live = phase === 'listening' || phase === 'speaking'

    useEffect(() => {
        const orb = orbRef.current
        if (!orb || !live) return
        let frame = 0
        const tick = () => {
            const raw = phase === 'speaking' ? getOutputVolume() : isMuted ? 0 : getInputVolume()
            const level = Math.min(1, Math.max(0, raw * 2.5))
            orb.style.setProperty('--voice-level', level.toFixed(3))
            frame = requestAnimationFrame(tick)
        }
        frame = requestAnimationFrame(tick)
        return () => {
            cancelAnimationFrame(frame)
            orb.style.setProperty('--voice-level', '0')
        }
    }, [live, phase, isMuted, getInputVolume, getOutputVolume])

    const busy = phase === 'requesting-mic' || phase === 'preparing' || phase === 'connecting'

    return (
        <div ref={orbRef} className={`voice-orb ${phase} ${isMuted ? 'muted' : ''}`} aria-hidden="true">
            <span className="voice-orb-ring" />
            <span className="voice-orb-core">
                {busy ? (
                    <Loader2 size={30} className="voice-spin" />
                ) : phase === 'speaking' ? (
                    <AudioLines size={30} />
                ) : isMuted ? (
                    <MicOff size={30} />
                ) : (
                    <Mic size={30} />
                )}
            </span>
        </div>
    )
}

function SuggestedEvents({ items }: { items: VoiceSuggestedEvent[] }) {
    if (items.length === 0) return null
    return (
        <section className="voice-events" aria-label="Wydarzenia z rozmowy">
            <h3>Wydarzenia z rozmowy</h3>
            <ul>
                {items.map(({ event, hasLocation }) => {
                    const time = formatEventTime(event)
                    return (
                        <li key={event.id}>
                            <strong>{event.title}</strong>
                            <span>
                                {formatEventDate(event)}
                                {time ? `, ${time}` : ''} · {event.venue.name}
                            </span>
                            <span className="voice-event-links">
                                {hasLocation ? (
                                    <a
                                        href={`https://www.openstreetmap.org/?mlat=${event.venue.lat}&mlon=${event.venue.lng}#map=17/${event.venue.lat}/${event.venue.lng}`}
                                        target="_blank"
                                        rel="noreferrer"
                                    >
                                        <MapPin size={13} />
                                        Pokaż na mapie
                                    </a>
                                ) : (
                                    <em>brak lokalizacji</em>
                                )}
                                <a href={event.url} target="_blank" rel="noreferrer">
                                    Strona wydarzenia
                                </a>
                            </span>
                        </li>
                    )
                })}
            </ul>
        </section>
    )
}

const LEG_MODES: Record<string, string> = {
    walk: 'pieszo',
    transit: 'komunikacją',
}

function osmLink(lat: number, lng: number): string {
    return `https://www.openstreetmap.org/?mlat=${lat}&mlon=${lng}#map=17/${lat}/${lng}`
}

// Plan dnia z narzędzia showPlanOnMap: punkt startu, kolejne punkty z dojazdem i plan B na deszcz
function PlanView({ plan }: { plan: VoicePlan | null }) {
    if (!plan || plan.stops.length === 0) return null
    const legTo = (order: number) => plan.legs.find((leg) => leg.toOrder === order) ?? null

    return (
        <section className="voice-events voice-plan" aria-label="Plan dnia z rozmowy">
            <h3>Plan dnia</h3>
            {plan.start && (
                <p className="voice-plan-start">
                    <MapPin size={13} />
                    Start: {plan.start.label ?? 'wybrany punkt'}
                </p>
            )}
            <ol>
                {plan.stops.map((stop) => {
                    const leg = legTo(stop.order)
                    const time = [stop.start, stop.end].filter(Boolean).join('–')
                    return (
                        <li key={`${stop.order}-${stop.eventId}`}>
                            {leg && (
                                <span className="voice-plan-leg">
                                    {leg.minutes > 0 ? `ok. ${leg.minutes} min ` : ''}
                                    {LEG_MODES[leg.mode] ?? leg.mode}
                                    {leg.mapsUrl && (
                                        <>
                                            {' · '}
                                            <a href={leg.mapsUrl} target="_blank" rel="noreferrer">
                                                trasa
                                            </a>
                                        </>
                                    )}
                                </span>
                            )}
                            <strong>
                                {stop.order}. {stop.title}
                            </strong>
                            {time && <span>{time}</span>}
                            <span className="voice-event-links">
                                {stop.lat !== null && stop.lng !== null ? (
                                    <a href={osmLink(stop.lat, stop.lng)} target="_blank" rel="noreferrer">
                                        <MapPin size={13} />
                                        Pokaż na mapie
                                    </a>
                                ) : (
                                    <em>brak lokalizacji</em>
                                )}
                                {stop.url && (
                                    <a href={stop.url} target="_blank" rel="noreferrer">
                                        Strona wydarzenia
                                    </a>
                                )}
                            </span>
                        </li>
                    )
                })}
            </ol>
            {plan.rainVariant.length > 0 && (
                <>
                    <h3>Plan B na deszcz</h3>
                    <ul>
                        {plan.rainVariant.map((event) => (
                            <li key={event.id}>
                                <strong>{event.title}</strong>
                                <span>
                                    {formatEventDate(event)} · {event.venue.name}
                                </span>
                                <span className="voice-event-links">
                                    <a href={event.url} target="_blank" rel="noreferrer">
                                        Strona wydarzenia
                                    </a>
                                </span>
                            </li>
                        ))}
                    </ul>
                </>
            )}
        </section>
    )
}

function VoicePanel({ onClose, agent }: { onClose: () => void; agent: VoiceAgent }) {
    const { phase, isActive, isBusy, isMuted, error, notice, transcript, suggested, plan, start, stop, toggleMute } =
        agent
    const transcriptRef = useRef<HTMLOListElement>(null)

    // Nowa wypowiedź → przewiń transkrypcję na dół
    useEffect(() => {
        const list = transcriptRef.current
        if (list) list.scrollTop = list.scrollHeight
    }, [transcript])

    // Stan połączenia: fazy z hooka + rozłączono / błąd (po zakończonej rozmowie)
    const disconnected = phase === 'idle' && (transcript.length > 0 || notice !== null)
    const statusClass = error ? 'error' : disconnected ? 'disconnected' : phase
    const statusLabel = error
        ? error.kind === 'mic-denied' || error.kind === 'mic-unavailable'
            ? 'Brak mikrofonu'
            : 'Błąd połączenia'
        : disconnected
          ? 'Rozłączono'
          : phase === 'listening' && isMuted
            ? 'Mikrofon wyciszony'
            : PHASE_LABELS[phase]
    const caption =
        phase === 'listening'
            ? isMuted
                ? 'Mikrofon wyciszony – włącz go, aby mówić.'
                : 'Słucham – możesz mówić.'
            : phase === 'speaking'
              ? 'Asystent odpowiada…'
              : null

    return (
        <section className="voice-panel">
            <header className="voice-panel-header">
                <div>
                    <strong id="voice-drawer-title">Neon AI</strong>
                    <span className="voice-subtitle">Twój głosowy asystent wydarzeń</span>
                    <span className={`voice-status ${statusClass}`} role="status" aria-live="polite">
                        <span className="voice-status-dot" />
                        {statusLabel}
                    </span>
                </div>
                <button
                    type="button"
                    className="voice-icon-button"
                    onClick={onClose}
                    aria-label={isBusy ? 'Zakończ rozmowę i zamknij panel' : 'Zamknij panel asystenta'}
                    title={isBusy ? 'Zakończ rozmowę i zamknij' : 'Zamknij'}
                >
                    <X size={18} />
                </button>
            </header>

            <div className="voice-stage">
                <VoiceOrb agent={agent} />

                {caption && (
                    <p className={`voice-caption ${phase}`} aria-hidden="true">
                        {caption}
                    </p>
                )}

                {!isBusy && transcript.length === 0 && !error && (
                    <p className="voice-hint">
                        Powiedz, skąd ruszasz i ile masz czasu, np. „Mam wolne popołudnie na Oruni, coś za darmo”.
                        Możesz mówić po polsku, angielsku lub ukraińsku.
                    </p>
                )}

                <div className="voice-controls">
                    {isBusy ? (
                        <>
                            <button
                                type="button"
                                className={`voice-round-button ${isMuted ? 'active' : ''}`}
                                onClick={toggleMute}
                                disabled={!isActive}
                                aria-pressed={isMuted}
                                aria-label={isMuted ? 'Włącz mikrofon' : 'Wycisz mikrofon'}
                                title={isMuted ? 'Włącz mikrofon' : 'Wycisz mikrofon'}
                            >
                                {isMuted ? <MicOff size={19} /> : <Mic size={19} />}
                            </button>
                            <button type="button" className="voice-end-button" onClick={stop}>
                                <PhoneOff size={17} />
                                Zakończ
                            </button>
                        </>
                    ) : (
                        <button type="button" className="submit-button voice-start-button" onClick={start}>
                            <Mic size={17} />
                            {transcript.length > 0 || error || notice ? 'Nowa rozmowa' : 'Rozpocznij rozmowę'}
                        </button>
                    )}
                </div>
            </div>

            {error && (
                <div className="voice-message error" role="alert">
                    <CircleAlert size={16} />
                    <span>{error.message}</span>
                </div>
            )}

            {notice && !error && (
                <div className="voice-message" role="status">
                    <Info size={16} />
                    <span>{notice}</span>
                </div>
            )}

            {transcript.length > 0 && (
                <ol className="voice-transcript" ref={transcriptRef} aria-label="Transkrypcja rozmowy" aria-live="polite">
                    {transcript.map((entry) => (
                        <li key={entry.id} className={`voice-line ${entry.role}`}>
                            <span className="voice-speaker">{entry.role === 'agent' ? 'Asystent' : 'Ty'}</span>
                            <p>{entry.text}</p>
                        </li>
                    ))}
                </ol>
            )}

            <VoiceMap plan={plan} suggested={suggested} />

            <PlanView plan={plan} />

            <SuggestedEvents items={suggested} />

            <p className="voice-privacy">
                Rozmowę obsługuje ElevenLabs. Nie podawaj danych osobowych – dzielnica wystarczy.
            </p>
        </section>
    )
}

export interface VoiceSessionProps {
    open: boolean // panel boczny otwarty
    onClose: () => void
}

// Stan rozmowy żyje w hooku; panel boczny (VoiceAssistant) decyduje tylko o widoczności.
// Zamknięcie panelu kończy rozmowę – od razu (open=false) i awaryjnie przy odmontowaniu.
function VoiceAssistantInner({ open, onClose }: VoiceSessionProps) {
    const agent = useVoiceAgent()
    const { isBusy, stop } = agent

    const stopRef = useRef(stop)
    const busyRef = useRef(isBusy)
    useEffect(() => {
        stopRef.current = stop
        busyRef.current = isBusy
    })

    useEffect(() => {
        if (!open && busyRef.current) stopRef.current()
    }, [open])

    useEffect(
        () => () => {
            if (busyRef.current) stopRef.current()
        },
        []
    )

    return <VoicePanel agent={agent} onClose={onClose} />
}

// Część z SDK ElevenLabs – wczytywana dynamicznie przy pierwszym otwarciu (VoiceAssistant.tsx).
function VoiceSession(props: VoiceSessionProps) {
    return (
        <ConversationProvider>
            <VoiceAssistantInner {...props} />
        </ConversationProvider>
    )
}

export default VoiceSession
