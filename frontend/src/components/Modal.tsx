import { useEffect } from 'react'
import type { ReactNode } from 'react'
import { X } from 'lucide-react'

import './ui.css'

type ModalProps = {
    title: string
    onClose: () => void
    children: ReactNode
    footer?: ReactNode
    size?: 'small' | 'large'
}

// Okno dialogowe w stylu aplikacji. Zamyka się klawiszem Escape i kliknięciem w tło.
function Modal({ title, onClose, children, footer, size = 'small' }: ModalProps) {
    useEffect(() => {
        const handleKey = (event: KeyboardEvent) => {
            if (event.key === 'Escape') onClose()
        }
        document.addEventListener('keydown', handleKey)
        return () => document.removeEventListener('keydown', handleKey)
    }, [onClose])

    return (
        <div className="ui-modal-overlay" onClick={onClose}>
            <div
                className={`ui-modal ${size}`}
                role="dialog"
                aria-modal="true"
                aria-label={title}
                onClick={(event) => event.stopPropagation()}
            >
                <div className="ui-modal-header">
                    <h2>{title}</h2>
                    <button type="button" className="ui-icon-button" onClick={onClose} aria-label="Zamknij">
                        <X size={19} />
                    </button>
                </div>

                <div className="ui-modal-body">{children}</div>

                {footer && <div className="ui-modal-footer">{footer}</div>}
            </div>
        </div>
    )
}

export default Modal
