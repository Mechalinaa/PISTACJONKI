import { RotateCcw, X } from 'lucide-react'

import SideDrawer from '../../components/SideDrawer'
import type { AccessibilityControls, AccessibilitySettings, TextSize } from './accessibilitySettings'

import './accessibility.css'

type AccessibilityPanelProps = {
    open: boolean
    onClose: () => void
    controls: AccessibilityControls
}

const TEXT_SIZES: { value: TextSize; label: string }[] = [
    { value: 'normal', label: 'Standardowy' },
    { value: 'large', label: 'Większy' },
    { value: 'largest', label: 'Największy' },
]

const TOGGLES: { key: keyof Omit<AccessibilitySettings, 'textSize'>; label: string }[] = [
    { key: 'highContrast', label: 'Wysoki kontrast' },
    { key: 'letterSpacing', label: 'Większe odstępy między literami' },
    { key: 'lineHeight', label: 'Większe odstępy między wierszami' },
    { key: 'reduceMotion', label: 'Ogranicz animacje' },
    { key: 'underlineLinks', label: 'Podkreślaj linki' },
    { key: 'strongFocus', label: 'Wyraźne zaznaczenie aktywnego elementu' },
]

// Panel „Dostępność” (przycisk w górnym pasku). Zmiany działają od razu i są zapamiętywane na tym urządzeniu.
function AccessibilityPanel({ open, onClose, controls }: AccessibilityPanelProps) {
    const { settings, update, reset, isDefault } = controls

    return (
        <SideDrawer open={open} onClose={onClose} labelledBy="a11y-title" className="a11y-drawer">
            <div className="a11y-panel">
                <header className="a11y-header">
                    <h2 id="a11y-title">Dostępność</h2>
                    <button type="button" className="a11y-close" onClick={onClose} aria-label="Zamknij panel dostępności">
                        <X size={20} />
                    </button>
                </header>

                <fieldset className="a11y-group">
                    <legend>Rozmiar tekstu</legend>
                    <div className="a11y-segmented">
                        {TEXT_SIZES.map((size) => (
                            <label key={size.value} className={settings.textSize === size.value ? 'selected' : ''}>
                                <input
                                    type="radio"
                                    name="a11y-text-size"
                                    value={size.value}
                                    checked={settings.textSize === size.value}
                                    onChange={() => update('textSize', size.value)}
                                />
                                <span>{size.label}</span>
                            </label>
                        ))}
                    </div>
                </fieldset>

                <ul className="a11y-toggles">
                    {TOGGLES.map((toggle) => (
                        <li key={toggle.key}>
                            <label className="a11y-toggle">
                                <span>{toggle.label}</span>
                                <input
                                    type="checkbox"
                                    role="switch"
                                    checked={settings[toggle.key]}
                                    onChange={(event) => update(toggle.key, event.target.checked)}
                                />
                                <span className="a11y-switch" aria-hidden="true" />
                            </label>
                        </li>
                    ))}
                </ul>

                <button type="button" className="a11y-reset" onClick={reset} disabled={isDefault}>
                    <RotateCcw size={17} aria-hidden="true" />
                    Przywróć ustawienia domyślne
                </button>
            </div>
        </SideDrawer>
    )
}

export default AccessibilityPanel
