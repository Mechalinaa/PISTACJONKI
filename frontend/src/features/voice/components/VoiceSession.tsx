import { Fragment, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ConversationProvider } from '@elevenlabs/react'
import { AudioLines, CircleAlert, Info, Loader2, MapPin, Mic, MicOff, PhoneOff, SendHorizontal, X } from 'lucide-react'

import { useVoiceAgent } from '../hooks/useVoiceAgent'
import VoiceMap from './VoiceMap'
import { recommendationPosition } from '../utils/recommendationPosition'
import GuestPlanPanel from '../../dayplans/components/GuestPlanPanel'
import RecommendedEvents from './RecommendedEvents'
import EventDetails from '../../discover/components/EventDetails'
import { useSavedEvents } from '../../discover/hooks/useSavedEvents'
import { useAuth } from '../../auth/useAuth'
import type { Event } from '../../discover/types/event'
import '../../discover/discover.css'
import type { VoiceAgent } from '../hooks/useVoiceAgent'
import type { VoicePhase, VoicePlan, VoiceSuggestedEvent } from '../types/voice'
import { formatEventDate, formatEventTime } from '../../discover/utils/eventUtils'
import { useTranslation } from 'react-i18next'
import { i18n } from '../../../i18n'
import { legModeLabel } from '../../../components/map/mapUtils'

// Style ładuje lekki VoiceAssistant (przycisk jest widoczny, zanim wczytamy SDK)

// Nazwy faz rozmowy: i18n/locales → voice.phases.*
const phaseLabel = (phase: VoicePhase): string => i18n.t(`voice.phases.${phase}`)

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
    const { t } = useTranslation()
    if (items.length === 0) return null
    return (
        <section className="voice-events" aria-label={t('voice.session.events')}>
            <h3>{t('voice.session.events')}</h3>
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
                                        {t('map.showOnMap')}
                                    </a>
                                ) : (
                                    <em>{t('voice.session.noLocation')}</em>
                                )}
                                <a href={event.url} target="_blank" rel="noreferrer">
                                    {t('events.eventPage')}
                                </a>
                            </span>
                        </li>
                    )
                })}
            </ul>
        </section>
    )
}


function osmLink(lat: number, lng: number): string {
    return `https://www.openstreetmap.org/?mlat=${lat}&mlon=${lng}#map=17/${lat}/${lng}`
}

// Plan dnia z narzędzia showPlanOnMap: punkt startu, kolejne punkty z dojazdem i plan B na deszcz
function PlanView({ plan }: { plan: VoicePlan | null }) {
    const { t } = useTranslation()
    if (!plan || plan.stops.length === 0) return null
    const legTo = (order: number) => plan.legs.find((leg) => leg.toOrder === order) ?? null

    return (
        <section className="voice-events voice-plan" aria-label={t('voice.session.planAria')}>
            <h3>{t('planPage.planAria')}</h3>
            {plan.start && (
                <p className="voice-plan-start">
                    <MapPin size={13} />
                    {t('filters.startLabel', { label: plan.start.label ?? t('voice.session.chosenPoint') })}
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
                                    {leg.minutes > 0 ? `${t('voice.session.approxMinutes', { minutes: leg.minutes })} ` : ''}
                                    {legModeLabel(leg.mode)}
                                    {leg.mapsUrl && (
                                        <>
                                            {' · '}
                                            <a href={leg.mapsUrl} target="_blank" rel="noreferrer">
                                                {t('voice.session.route')}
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
                                        {t('map.showOnMap')}
                                    </a>
                                ) : (
                                    <em>{t('voice.session.noLocation')}</em>
                                )}
                                {stop.url && (
                                    <a href={stop.url} target="_blank" rel="noreferrer">
                                        {t('events.eventPage')}
                                    </a>
                                )}
                            </span>
                        </li>
                    )
                })}
            </ol>
            {plan.rainVariant.length > 0 && (
                <>
                    <h3>{t('voice.session.planB')}</h3>
                    <ul>
                        {plan.rainVariant.map((event) => (
                            <li key={event.id}>
                                <strong>{event.title}</strong>
                                <span>
                                    {formatEventDate(event)} · {event.venue.name}
                                </span>
                                <span className="voice-event-links">
                                    <a href={event.url} target="_blank" rel="noreferrer">
                                        {t('events.eventPage')}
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
    const { t } = useTranslation()
    const {
        phase,
        mode,
        isActive,
        isBusy,
        isMuted,
        error,
        notice,
        transcript,
        suggested,
        plan,
        recommendations,
        retryRecommendation,
        start,
        sendText,
        stop,
        toggleMute,
    } = agent
    const scrollRef = useRef<HTMLDivElement>(null)
    const [draft, setDraft] = useState('')
    // Szczegóły wydarzenia z karty – istniejący widok EventDetails, otwierany NAD rozmową,
    // więc sesja ElevenLabs trwa dalej, a zamknięcie szczegółów wraca do rozmowy
    const [details, setDetails] = useState<Event | null>(null)
    const [saveHint, setSaveHint] = useState(false)
    const { status: authStatus, me } = useAuth()
    const isLoggedIn = authStatus === 'authenticated'
    const saved = useSavedEvents(isLoggedIn && me ? me.id : null)

    // Nowa wiadomość albo nowe karty → przewiń rozmowę na dół
    useEffect(() => {
        const box = scrollRef.current
        if (box) box.scrollTop = box.scrollHeight
    }, [transcript, suggested, plan, error, recommendations])

    // Karty pokazujemy PO wypowiedzi agenta, w której je poleca (agent wywołuje narzędzie, zanim zacznie mówić)
    const recommendationsAt = (position: number) =>
        recommendations
            .filter((item) => recommendationPosition(transcript, item.afterIndex, isBusy) === position)
            .map((item) => (
                <li key={item.id} className="voice-line recommendations">
                    <RecommendedEvents recommendation={item} onOpen={setDetails} onRetry={retryRecommendation} />
                </li>
            ))

    const voiceBusy = isBusy && mode !== 'text' // rozmowa głosowa trwa albo się łączy
    const voiceLive = voiceBusy && (phase === 'listening' || phase === 'speaking')

    // Stan połączenia: fazy z hooka + rozłączono / błąd (po zakończonej rozmowie)
    const disconnected = phase === 'idle' && (transcript.length > 0 || notice !== null)
    let statusClass: string = error ? 'error' : disconnected ? 'disconnected' : phase
    let statusLabel: string
    if (error) {
        statusLabel = error.kind === 'mic-denied' || error.kind === 'mic-unavailable' ? t('voice.session.noMic') : t('voice.session.connectionError')
    } else if (disconnected) statusLabel = t('voice.session.disconnected')
    else if (phase === 'idle') statusLabel = t('voice.session.ready')
    else if (mode === 'text' && isActive) {
        statusLabel = t('voice.session.chatConnected')
        statusClass = 'listening'
    } else if (phase === 'listening' && isMuted) statusLabel = t('voice.session.micMuted')
    else statusLabel = phaseLabel(phase)

    // Ostatnia wiadomość jest nasza, a rozmowa trwa → agent przygotowuje odpowiedź
    const awaitingReply = transcript.length > 0 && transcript[transcript.length - 1].role === 'user' && isBusy && !error

    const submit = (event?: FormEvent) => {
        event?.preventDefault()
        if (!draft.trim()) return
        sendText(draft)
        setDraft('')
    }

    return (
        <section className="voice-panel voice-chat">
            <header className="voice-panel-header">
                <div>
                    <h2 id="voice-drawer-title">GdańskSięDzieje AI</h2>
                    <span className="voice-subtitle">{t('voice.session.subtitle')}</span>
                    <span className={`voice-status ${statusClass}`} role="status" aria-live="polite">
                        <span className="voice-status-dot" aria-hidden="true" />
                        {statusLabel}
                    </span>
                </div>
                <button
                    type="button"
                    className="voice-close-button"
                    onClick={onClose}
                    aria-label={isBusy ? t('voice.session.endAndClose') : t('voice.session.closeAgent')}
                >
                    <X size={22} aria-hidden="true" />
                    <span>{t('common.close')}</span>
                </button>
            </header>

            {/* Pasek rozmowy głosowej – tylko gdy trwa */}
            {voiceBusy && (
                <div className="voice-callbar">
                    <VoiceOrb agent={agent} />
                    <p className={`voice-caption ${phase}`}>
                        {phase === 'speaking'
                            ? t('voice.session.agentSpeaking')
                            : phase === 'listening'
                              ? isMuted
                                  ? t('voice.session.micMuted')
                                  : t('voice.session.listening')
                              : phaseLabel(phase)}
                    </p>
                    <div className="voice-callbar-actions">
                        <button
                            type="button"
                            className={`voice-round-button ${isMuted ? 'active' : ''}`}
                            onClick={toggleMute}
                            disabled={!voiceLive}
                            aria-pressed={isMuted}
                            aria-label={isMuted ? t('voice.session.unmute') : t('voice.session.mute')}
                            title={isMuted ? t('voice.session.unmute') : t('voice.session.mute')}
                        >
                            {isMuted ? <MicOff size={19} /> : <Mic size={19} />}
                        </button>
                        <button type="button" className="voice-end-button" onClick={stop}>
                            <PhoneOff size={17} />
                            {t('voice.session.end')}
                        </button>
                    </div>
                </div>
            )}

            <div className="voice-chat-scroll" ref={scrollRef}>
                {transcript.length === 0 && !error && !voiceBusy && (
                    <p className="voice-hint">{t('voice.session.hint')}</p>
                )}

                {(transcript.length > 0 || recommendations.length > 0) && (
                    <ol className="voice-transcript" aria-label={t('voice.session.history')} aria-live="polite">
                        {/* Karty z display_recommended_events wstawiamy w miejscu rozmowy, w którym agent je polecił */}
                        {recommendationsAt(0)}
                        {transcript.map((entry, index) => (
                            <Fragment key={entry.id}>
                                <li className={`voice-line ${entry.role}`}>
                                    <span className="voice-speaker">{entry.role === 'agent' ? t('voice.session.agent') : t('voice.session.you')}</span>
                                    <p>{entry.text}</p>
                                </li>
                                {recommendationsAt(index + 1)}
                            </Fragment>
                        ))}
                    </ol>
                )}

                {awaitingReply && (
                    <p className="voice-typing" role="status">
                        <Loader2 size={15} className="voice-spin" aria-hidden="true" />
                        {phase === 'preparing' || phase === 'connecting' ? t('voice.session.connecting') : t('voice.session.replying')}
                    </p>
                )}

                {error && (
                    <div className="voice-message error" role="alert">
                        <CircleAlert size={16} aria-hidden="true" />
                        <span>{error.message}</span>
                    </div>
                )}

                {notice && !error && (
                    <div className="voice-message" role="status">
                        <Info size={16} aria-hidden="true" />
                        <span>{notice}</span>
                    </div>
                )}

                <VoiceMap plan={plan} suggested={suggested} />

                <PlanView plan={plan} />

                <SuggestedEvents items={suggested} />
            </div>

            {details && (
                <EventDetails
                    event={details}
                    match={null}
                    isGroup={false}
                    isSaved={isLoggedIn && saved.isSaved(details.id)}
                    onToggleSave={(id) => {
                        if (isLoggedIn) saved.toggleSaved(id)
                        else setSaveHint(true)
                    }}
                    onClose={() => {
                        setDetails(null)
                        setSaveHint(false)
                    }}
                />
            )}
            {saveHint && details && (
                <p className="voice-save-hint" role="status">
                    {t('voice.session.loginToSave')}
                </p>
            )}

            <form className="voice-composer" onSubmit={submit}>
                <label htmlFor="voice-chat-input" className="visually-hidden">
                    {t('voice.session.messageLabel')}
                </label>
                <textarea
                    id="voice-chat-input"
                    rows={1}
                    value={draft}
                    onChange={(event) => setDraft(event.target.value)}
                    onKeyDown={(event) => {
                        // Enter wysyła, Shift+Enter – nowa linia
                        if (event.key === 'Enter' && !event.shiftKey) {
                            event.preventDefault()
                            submit()
                        }
                    }}
                    placeholder={t('voice.session.placeholder')}
                    maxLength={1000}
                />
                <button
                    type="button"
                    className={`voice-composer-mic ${voiceBusy ? 'active' : ''}`}
                    onClick={() => (voiceBusy ? stop() : void start('voice'))}
                    aria-pressed={voiceBusy}
                    aria-label={voiceBusy ? t('voice.session.endVoice') : t('voice.session.talkVoice')}
                    title={voiceBusy ? t('voice.session.endVoice') : t('voice.session.talkVoice')}
                >
                    {voiceBusy ? <PhoneOff size={20} /> : <Mic size={20} />}
                </button>
                <button type="submit" className="voice-composer-send" disabled={!draft.trim()} aria-label={t('voice.session.send')} title={t('voice.session.sendShort')}>
                    <SendHorizontal size={20} />
                </button>
            </form>

            <p className="voice-privacy">{t('voice.session.privacy')}</p>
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

    // Gość planuje dzień tylko tutaj: plan w tej przeglądarce, panel po lewej stronie rozmowy
    const { status } = useAuth()
    if (status !== 'authenticated') {
        return (
            <div className="voice-with-plan">
                <GuestPlanPanel />
                <VoicePanel agent={agent} onClose={onClose} />
            </div>
        )
    }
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
