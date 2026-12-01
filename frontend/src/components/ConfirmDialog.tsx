import { useState } from 'react'
import type { ReactNode } from 'react'
import { CircleAlert } from 'lucide-react'

import { describeApiError } from '../services/apiErrors'
import Modal from './Modal'

type ConfirmDialogProps = {
    title: string
    children: ReactNode // opis skutków operacji
    confirmLabel: string
    onConfirm: () => Promise<void> // operacja do wykonania po potwierdzeniu
    onClose: () => void
    danger?: boolean
}

// Potwierdzenie przed operacją nieodwracalną (usuwanie, wychodzenie z grupy…).
// Sam wykonuje operację, pokazuje stan „w toku” i ewentualny błąd.
function ConfirmDialog({ title, children, confirmLabel, onConfirm, onClose, danger = true }: ConfirmDialogProps) {
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')

    const handleConfirm = async () => {
        setBusy(true)
        setError('')
        try {
            await onConfirm()
            onClose()
        } catch (err) {
            setError(describeApiError(err))
            setBusy(false)
        }
    }

    return (
        <Modal
            title={title}
            onClose={busy ? () => {} : onClose}
            footer={
                <>
                    <button type="button" className="ui-button-outline" onClick={onClose} disabled={busy}>
                        Anuluj
                    </button>
                    <button
                        type="button"
                        className={danger ? 'ui-button-danger' : 'submit-button'}
                        onClick={handleConfirm}
                        disabled={busy}
                    >
                        {busy ? 'Chwileczkę…' : confirmLabel}
                    </button>
                </>
            }
        >
            <div className="ui-confirm-text">{children}</div>

            {error && (
                <div className="ui-alert error" role="alert">
                    <CircleAlert size={17} />
                    {error}
                </div>
            )}
        </Modal>
    )
}

export default ConfirmDialog
