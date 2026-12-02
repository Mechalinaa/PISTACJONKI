import { useEffect, useState } from 'react'

// Większe pinezki, gdy w panelu „Dostępność” wybrano większy tekst
// (atrybut data-text-size na <html>, features/accessibility/accessibilitySettings.ts).
function readLargeText(): boolean {
    if (typeof document === 'undefined') return false
    const size = document.documentElement.dataset.textSize
    return size === 'large' || size === 'largest'
}

export function useLargeMarkers(override?: boolean): boolean {
    const [largeText, setLargeText] = useState(readLargeText)

    useEffect(() => {
        const update = () => setLargeText(readLargeText())
        const observer = new MutationObserver(update)
        observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-text-size'] })
        update()
        return () => observer.disconnect()
    }, [])

    return override ?? largeText
}
