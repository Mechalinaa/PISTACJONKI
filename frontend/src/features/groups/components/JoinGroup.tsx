import { useState } from 'react'
import type { FormEvent } from 'react'
import { CircleAlert, CircleCheck, Info, KeyRound } from 'lucide-react'

import { toApiError } from '../../../services/apiClient'
import { describeApiError } from '../../../services/apiErrors'
import { joinGroup } from '../services/groupsService'
import type { GroupDetails } from '../types/group'
import { clearPendingJoinCode, formatInviteCode, isValidInviteCode, normalizeInviteCode } from '../utils/inviteCode'
import { useTranslation } from 'react-i18next'

type JoinGroupProps = {
    initialCode: string | null // kod z linku /join/KOD
    myGroupIds: string[] // do rozpoznania ponownego dołączenia
    onJoined: (group: GroupDetails) => void
    onOpenGroup: (groupId: string) => void
    onPendingJoinHandled: () => void
}

type Result = { kind: 'joined' | 'alreadyMember'; group: GroupDetails } | null

// Dołączanie do grupy kodem zaproszenia (POST /api/groups/join)
function JoinGroup({ initialCode, myGroupIds, onJoined, onOpenGroup, onPendingJoinHandled }: JoinGroupProps) {
    const { t } = useTranslation()
    const [code, setCode] = useState(initialCode ? formatInviteCode(initialCode) : '')
    const [error, setError] = useState('')
    const [result, setResult] = useState<Result>(null)
    const [busy, setBusy] = useState(false)

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        setResult(null)

        // Wielkość liter, spacje i myślniki nie mają znaczenia (kontrakt backendu)
        const normalized = normalizeInviteCode(code)
        if (!isValidInviteCode(normalized)) {
            setError(t('groups.join.invalidFormat'))
            return
        }

        setBusy(true)
        setError('')
        try {
            const group = await joinGroup(normalized)
            // Ponowne dołączenie zwraca 200 i niczego nie zmienia
            const alreadyMember = myGroupIds.includes(group.id)
            setResult({ kind: alreadyMember ? 'alreadyMember' : 'joined', group })
            setCode('')
            clearPendingJoinCode()
            onPendingJoinHandled()
            onJoined(group)
        } catch (err) {
            const apiError = toApiError(err)
            setError(describeApiError(apiError))
            // Kod z linku, który nie działa, nie powinien wracać po odświeżeniu
            if (['INVITE_CODE_INVALID', 'INVITE_CODE_EXPIRED', 'GROUP_FULL'].includes(apiError.code)) {
                clearPendingJoinCode()
                onPendingJoinHandled()
            }
        } finally {
            setBusy(false)
        }
    }

    return (
        <section className={`ui-card join-group ${initialCode ? 'highlight' : ''}`}>
            <div className="join-group-heading">
                <div className="heading-icon">
                    <KeyRound size={19} />
                </div>
                <div>
                    <h3>{t('groups.join.title')}</h3>
                    <p className="ui-muted">
                        {initialCode
                            ? t('groups.join.invited')
                            : t('groups.join.hint')}
                    </p>
                </div>
            </div>

            <form className="join-group-form" onSubmit={handleSubmit} noValidate>
                <input
                    type="text"
                    value={code}
                    placeholder="ABCD-EFGH"
                    aria-label={t('groups.join.codeAria')}
                    autoComplete="off"
                    spellCheck={false}
                    maxLength={20}
                    onChange={(e) => {
                        setCode(e.target.value)
                        setError('')
                    }}
                    aria-invalid={Boolean(error)}
                />
                <button type="submit" className="submit-button" disabled={busy}>
                    {busy ? t('groups.join.joining') : t('groups.join.join')}
                </button>
            </form>

            {error && (
                <div className="ui-alert error" role="alert">
                    <CircleAlert size={17} />
                    {error}
                </div>
            )}

            {result && (
                <div className={`ui-alert ${result.kind === 'joined' ? 'success' : 'info'}`} role="status">
                    {result.kind === 'joined' ? <CircleCheck size={17} /> : <Info size={17} />}
                    <div>
                        {result.kind === 'joined'
                            ? t('groups.join.joined', { name: result.group.name })
                            : t('groups.join.already', { name: result.group.name })}
                        <br />
                        <button type="button" className="text-button" onClick={() => onOpenGroup(result.group.id)}>
                            {t('groups.join.open')}
                        </button>
                    </div>
                </div>
            )}
        </section>
    )
}

export default JoinGroup
