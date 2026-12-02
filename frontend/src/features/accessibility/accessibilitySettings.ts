// Ustawienia dostępności – zapisywane w localStorage (działa też dla gościa) i stosowane
// do całej strony przez atrybuty data-* na <html> (style w accessibility.css).

import { useEffect, useState } from 'react'

export type TextSize = 'normal' | 'large' | 'largest'

export interface AccessibilitySettings {
    textSize: TextSize
    highContrast: boolean
    letterSpacing: boolean // większe odstępy między literami i słowami
    lineHeight: boolean // większe odstępy między wierszami
    reduceMotion: boolean
    underlineLinks: boolean
    strongFocus: boolean // wyraźniejsze obramowanie zaznaczonego elementu
}

const STORAGE_KEY = 'gsd.accessibility'
// Dawny przełącznik „Tryb dostępności” (on/off) – przenosimy jako większy tekst i wyraźny fokus
const LEGACY_KEY = 'smartapp.accessibility'

export const DEFAULT_SETTINGS: AccessibilitySettings = {
    textSize: 'normal',
    highContrast: false,
    letterSpacing: false,
    lineHeight: false,
    reduceMotion: false,
    underlineLinks: false,
    strongFocus: false,
}

function systemPrefersReducedMotion(): boolean {
    return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
}

function load(): AccessibilitySettings {
    try {
        const text = localStorage.getItem(STORAGE_KEY)
        if (text) return { ...DEFAULT_SETTINGS, ...(JSON.parse(text) as Partial<AccessibilitySettings>) }
    } catch {
        // uszkodzony zapis – wracamy do domyślnych
    }
    const legacyOn = localStorage.getItem(LEGACY_KEY) === 'on'
    return {
        ...DEFAULT_SETTINGS,
        reduceMotion: systemPrefersReducedMotion(),
        ...(legacyOn ? { textSize: 'large', strongFocus: true } : {}),
    }
}

function apply(settings: AccessibilitySettings) {
    const root = document.documentElement
    root.dataset.textSize = settings.textSize
    const flags: [keyof AccessibilitySettings, string][] = [
        ['highContrast', 'highContrast'],
        ['letterSpacing', 'letterSpacing'],
        ['lineHeight', 'lineHeight'],
        ['reduceMotion', 'reduceMotion'],
        ['underlineLinks', 'underlineLinks'],
        ['strongFocus', 'strongFocus'],
    ]
    for (const [key, attribute] of flags) {
        if (settings[key]) root.dataset[attribute] = 'on'
        else delete root.dataset[attribute]
    }
}

// Stan ustawień dla całej aplikacji (używany raz – w App). Zmiany działają od razu.
export function useAccessibilitySettings() {
    const [settings, setSettings] = useState<AccessibilitySettings>(load)

    useEffect(() => {
        apply(settings)
        localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
    }, [settings])

    const update = <K extends keyof AccessibilitySettings>(key: K, value: AccessibilitySettings[K]) =>
        setSettings((current) => ({ ...current, [key]: value }))

    const reset = () => setSettings(DEFAULT_SETTINGS)

    const isDefault = (Object.keys(DEFAULT_SETTINGS) as (keyof AccessibilitySettings)[]).every(
        (key) => settings[key] === DEFAULT_SETTINGS[key]
    )

    return { settings, update, reset, isDefault }
}

export type AccessibilityControls = ReturnType<typeof useAccessibilitySettings>
