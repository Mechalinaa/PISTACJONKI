import { useState } from 'react'
import { Check, CircleAlert, Copy, Link2, RefreshCw, UserPlus } from 'lucide-react'

import ConfirmDialog from '../../../components/ConfirmDialog'
import { describeApiError } from '../../../services/apiErrors'
import { formatDateTime } from '../../../utils/format'
import { generateInviteCode } from '../services/groupsService'
import type { InviteCode as InviteCodeData } from '../types/group'
import { buildInviteLink, formatInviteCode } from '../utils/inviteCode'

type InviteCodeProps = {
    groupId: string
    invite: InviteCodeData | null // aktywny kod (widzi go tylko właściciel)
    onGenerated: () => void
}

type Copied = 'code' | 'link' | null

// Sekcja „Zaproś do grupy” – tylko dla właściciela
function InviteCode({ groupId, invite, onGenerated }: InviteCodeProps) {
    const [fresh, setFresh] = useState<InviteCodeData | null>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [copied, setCopied] = useState<Copied>(null)
    const [confirmRegenerate, setConfirmRegenerate] = useState(false)

    // Świeżo wygenerowany kod ma pierwszeństwo przed tym z GET /api/groups/{id}.
    // Backend zwraca `invite` tylko dla aktywnego (niewygasłego) kodu.
    const current = fresh ?? invite

    const generate = async () => {
        const code = await generateInviteCode(groupId)
        setFresh(code)
        setCopied(null)
        onGenerated()
    }

    const handleFirstGenerate = async () => {
        setBusy(true)
        setError('')
        try {
            await generate()
        } catch (err) {
            setError(describeApiError(err))
        } finally {
            setBusy(false)
        }
    }

    const copy = async (what: 'code' | 'link') => {
        if (!current) return
        const text = what === 'code' ? formatInviteCode(current.code) : buildInviteLink(current.code)
        try {
            await navigator.clipboard.writeText(text)
            setCopied(what)
            setError('')
        } catch {
            setError('Nie udało się skopiować automatycznie – zaznacz kod i skopiuj go ręcznie.')
        }
    }

    return (
        <section className="ui-card invite-card">
            <div className="invite-heading">
                <div className="heading-icon">
                    <UserPlus size={19} />
                </div>
                <div>
                    <h3>Zaproś do grupy</h3>
                    <p className="ui-muted">
                        Wyślij kod lub link osobom, które mają dołączyć. Kod jest ważny 7 dni.
                    </p>
                </div>
            </div>

            {current ? (
                <>
                    <div className="invite-code-box">
                        <code aria-label="Kod zaproszenia">{formatInviteCode(current.code)}</code>
                        <span>Ważny do {formatDateTime(current.expiresAt)}</span>
                    </div>

                    <div className="invite-actions">
                        <button type="button" className="ui-button-outline" onClick={() => void copy('code')}>
                            {copied === 'code' ? <Check size={15} /> : <Copy size={15} />}
                            {copied === 'code' ? 'Skopiowano kod' : 'Kopiuj kod'}
                        </button>
                        <button type="button" className="ui-button-outline" onClick={() => void copy('link')}>
                            {copied === 'link' ? <Check size={15} /> : <Link2 size={15} />}
                            {copied === 'link' ? 'Skopiowano link' : 'Kopiuj link'}
                        </button>
                        <button type="button" className="text-button" onClick={() => setConfirmRegenerate(true)}>
                            <RefreshCw size={14} />
                            Nowy kod
                        </button>
                    </div>

                    <p className="ui-field-hint">Wygenerowanie nowego kodu unieważnia obecny.</p>
                </>
            ) : (
                <>
                    <p className="ui-muted invite-empty">Grupa nie ma teraz aktywnego kodu zaproszenia.</p>
                    <button type="button" className="submit-button" onClick={handleFirstGenerate} disabled={busy}>
                        {busy ? 'Generuję…' : 'Wygeneruj kod zaproszenia'}
                    </button>
                </>
            )}

            {error && (
                <div className="ui-alert error" role="alert">
                    <CircleAlert size={17} />
                    {error}
                </div>
            )}

            {confirmRegenerate && (
                <ConfirmDialog
                    title="Wygenerować nowy kod?"
                    confirmLabel="Wygeneruj nowy kod"
                    danger={false}
                    onClose={() => setConfirmRegenerate(false)}
                    onConfirm={generate}
                >
                    <p>
                        Obecny kod <strong>{current && formatInviteCode(current.code)}</strong> przestanie
                        działać. Osoby, które go dostały, a jeszcze nie dołączyły, będą potrzebowały nowego.
                    </p>
                </ConfirmDialog>
            )}
        </section>
    )
}

export default InviteCode
