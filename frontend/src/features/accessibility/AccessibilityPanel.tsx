import { RotateCcw, X } from 'lucide-react'

import SideDrawer from '../../components/SideDrawer'
import type { AccessibilityControls, AccessibilitySettings, TextSize } from './accessibilitySettings'
import { useTranslation } from 'react-i18next'

import './accessibility.css'

type AccessibilityPanelProps = {
    open: boolean
    onClose: () => void
    controls: AccessibilityControls
}

// Etykiety: i18n/locales → a11y.textSizes.* i a11y.toggles.*
const TEXT_SIZES: TextSize[] = ['normal', 'large', 'largest']

const TOGGLES: (keyof Omit<AccessibilitySettings, 'textSize'>)[] = [
    'highContrast',
    'letterSpacing',
    'lineHeight',
    'reduceMotion',
    'underlineLinks',
    'strongFocus',
]

// Panel „Dostępność” (przycisk w górnym pasku). Zmiany działają od razu i są zapamiętywane na tym urządzeniu.
function AccessibilityPanel({ open, onClose, controls }: AccessibilityPanelProps) {
    const { t } = useTranslation()
    const { settings, update, reset, isDefault } = controls

    return (
        <SideDrawer open={open} onClose={onClose} labelledBy="a11y-title" className="a11y-drawer">
            <div className="a11y-panel">
                <header className="a11y-header">
                    <h2 id="a11y-title">{t('nav.accessibility')}</h2>
                    <button type="button" className="a11y-close" onClick={onClose} aria-label={t('a11y.close')}>
                        <X size={20} />
                    </button>
                </header>

                <fieldset className="a11y-group">
                    <legend>{t('a11y.textSize')}</legend>
                    <div className="a11y-segmented">
                        {TEXT_SIZES.map((size) => (
                            <label key={size} className={settings.textSize === size ? 'selected' : ''}>
                                <input
                                    type="radio"
                                    name="a11y-text-size"
                                    value={size}
                                    checked={settings.textSize === size}
                                    onChange={() => update('textSize', size)}
                                />
                                <span>{t(`a11y.textSizes.${size}`)}</span>
                            </label>
                        ))}
                    </div>
                </fieldset>

                <ul className="a11y-toggles">
                    {TOGGLES.map((toggle) => (
                        <li key={toggle}>
                            <label className="a11y-toggle">
                                <span>{t(`a11y.toggles.${toggle}`)}</span>
                                <input
                                    type="checkbox"
                                    role="switch"
                                    checked={settings[toggle]}
                                    onChange={(event) => update(toggle, event.target.checked)}
                                />
                                <span className="a11y-switch" aria-hidden="true" />
                            </label>
                        </li>
                    ))}
                </ul>

                <button type="button" className="a11y-reset" onClick={reset} disabled={isDefault}>
                    <RotateCcw size={17} aria-hidden="true" />
                    {t('a11y.reset')}
                </button>
            </div>
        </SideDrawer>
    )
}

export default AccessibilityPanel
