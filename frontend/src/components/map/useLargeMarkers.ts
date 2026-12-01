import { useEffect, useState } from 'react'

// Tryb dostępności aplikacji to klasa .accessible na .app (App.tsx, przełącznik w Topbar).
// Mapa obserwuje tę klasę, żeby nie przekazywać stanu przez wszystkie strony.
function readAccessible(): boolean {
    if (typeof document === 'undefined') return false
    return document.querySelector('.app')?.classList.contains('accessible') ?? false
}

export function useLargeMarkers(override?: boolean): boolean {
    const [accessible, setAccessible] = useState(readAccessible)

    useEffect(() => {
        const app = document.querySelector('.app')
        if (!app) return
        const update = () => setAccessible(app.classList.contains('accessible'))
        const observer = new MutationObserver(update)
        observer.observe(app, { attributes: true, attributeFilter: ['class'] })
        update()
        return () => observer.disconnect()
    }, [])

    return override ?? accessible
}
