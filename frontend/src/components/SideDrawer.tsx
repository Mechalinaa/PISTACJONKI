import { useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'

import './SideDrawer.css'

// Wysuwany z prawej panel boczny (wielokrotnego użytku).
//
// - Odpowiada tylko za prezentację: animację, overlay, Escape, blokadę przewijania i fokus.
// - Zawartość montuje przy otwarciu i odmontowuje po animacji zamknięcia.
// - Fokus: przy otwarciu na pierwszy element panelu, pętla Tab wewnątrz, przy zamknięciu wraca
//   do elementu, który panel otworzył.

const ANIMATION_MS = 280

const FOCUSABLE =
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

interface SideDrawerProps {
    open: boolean
    onClose: () => void
    labelledBy: string // id nagłówka w zawartości (aria-labelledby)
    className?: string
    children: ReactNode
}

function SideDrawer({ open, onClose, labelledBy, className = '', children }: SideDrawerProps) {
    const [rendered, setRendered] = useState(open)
    const [visible, setVisible] = useState(false)
    const panelRef = useRef<HTMLDivElement>(null)
    const onCloseRef = useRef(onClose)
    useEffect(() => {
        onCloseRef.current = onClose
    })

    // Otwarcie montuje panel od razu (aktualizacja stanu w trakcie renderu – wzorzec z dokumentacji Reacta)
    if (open && !rendered) setRendered(true)

    // Klatkę po zamontowaniu klasa "open" (animacja wejścia); po zamknięciu animacja, potem odmontowanie
    useEffect(() => {
        if (open) {
            // Timer zamiast requestAnimationFrame – działa też w karcie w tle
            const timer = window.setTimeout(() => setVisible(true), 20)
            return () => window.clearTimeout(timer)
        }
        const timer = window.setTimeout(() => {
            setVisible(false)
            setRendered(false)
        }, ANIMATION_MS)
        return () => window.clearTimeout(timer)
    }, [open])

    // Escape, pętla fokusu, blokada przewijania tła i powrót fokusu
    useEffect(() => {
        if (!open) return
        const previouslyFocused = document.activeElement as HTMLElement | null
        const previousOverflow = document.body.style.overflow
        document.body.style.overflow = 'hidden'

        const focusTimer = window.setTimeout(() => {
            const panel = panelRef.current
            const first = panel?.querySelector<HTMLElement>(FOCUSABLE)
            ;(first ?? panel)?.focus()
        }, 0)

        const onKeyDown = (event: KeyboardEvent) => {
            // Otwarte okno wewnątrz panelu (np. szczegóły wydarzenia) – Escape zamyka tylko je,
            // a pętla Tab obejmuje tylko to okno
            const nested = panelRef.current?.querySelector<HTMLElement>('[role="dialog"]') ?? null
            if (event.key === 'Escape') {
                if (nested) return
                event.stopPropagation()
                onCloseRef.current()
                return
            }
            const scope = nested ?? panelRef.current
            if (event.key !== 'Tab' || !scope) return
            const items = [...scope.querySelectorAll<HTMLElement>(FOCUSABLE)]
            if (items.length === 0) {
                event.preventDefault()
                return
            }
            const first = items[0]
            const last = items[items.length - 1]
            const active = document.activeElement
            if (event.shiftKey && (active === first || !scope.contains(active))) {
                event.preventDefault()
                last.focus()
            } else if (!event.shiftKey && active === last) {
                event.preventDefault()
                first.focus()
            }
        }
        document.addEventListener('keydown', onKeyDown)

        return () => {
            window.clearTimeout(focusTimer)
            document.removeEventListener('keydown', onKeyDown)
            document.body.style.overflow = previousOverflow
            previouslyFocused?.focus?.()
        }
    }, [open])

    if (!rendered) return null

    return (
        <div className={`side-drawer-root ${open && visible ? 'open' : ''}`}>
            <div className="side-drawer-overlay" onClick={onClose} aria-hidden="true" />
            <div
                ref={panelRef}
                className={`side-drawer ${className}`}
                role="dialog"
                aria-modal="true"
                aria-labelledby={labelledBy}
                tabIndex={-1}
            >
                {children}
            </div>
        </div>
    )
}

export default SideDrawer
