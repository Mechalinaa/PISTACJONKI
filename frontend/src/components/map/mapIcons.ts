import L from 'leaflet'

// Własne pinezki (divIcon) zamiast domyślnych obrazków Leafleta – te w Vite się nie wczytują,
// a numer na pinezce łączy mapę z listą obok niej.

export type PinVariant = 'event' | 'suggestion' | 'start' | 'rain'

// Ikona flagi startu (inline SVG – bez renderowania Reacta do stringa)
const START_SVG =
    '<svg viewBox="0 0 24 24" width="55%" height="55%" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 22V4"/><path d="M4 4h12l-2 4 2 4H4"/></svg>'

const escapeHtml = (text: string) =>
    text.replace(/[&<>"']/g, (char) => `&#${char.charCodeAt(0)};`)

const cache = new Map<string, L.DivIcon>()

// label: tekst na pinezce (numer, litera); count > 1 → plakietka z liczbą wydarzeń w tym miejscu
export function pinIcon(variant: PinVariant, label: string, large: boolean, count = 1): L.DivIcon {
    const cacheKey = `${variant}|${label}|${large}|${count}`
    const cached = cache.get(cacheKey)
    if (cached) return cached

    const size = large ? 50 : 38
    const tip = large ? 12 : 9
    const content = variant === 'start' ? START_SVG : `<span class="gm-pin-label">${escapeHtml(label)}</span>`
    const badge = count > 1 ? `<span class="gm-pin-count">${count}</span>` : ''

    const icon = L.divIcon({
        className: 'gm-marker',
        html: `<div class="gm-pin gm-pin--${variant}${large ? ' gm-pin--large' : ''}" style="--gm-pin-size:${size}px">${content}${badge}</div>`,
        iconSize: [size, size + tip],
        iconAnchor: [size / 2, size + tip],
        popupAnchor: [0, -(size + tip) + 4],
        tooltipAnchor: [size / 2, -(size / 2 + tip)],
    })
    cache.set(cacheKey, icon)
    return icon
}
