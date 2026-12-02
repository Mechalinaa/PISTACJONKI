import { useState } from 'react'
import { ShieldCheck } from 'lucide-react'
import { useTranslation } from 'react-i18next'

import '../profiles.css'

type HealthConsentProps = {
    // Wywoływane po zaznaczeniu checkboxa i kliknięciu – wysyła zgodę (i np. ponawia zapis)
    onConsent: () => Promise<void>
    confirmLabel: string
    // Opcjonalna alternatywa bez zgody, np. „Zapisz bez potrzeb zdrowotnych”
    onDecline?: () => void
    declineLabel?: string
    busy?: boolean
}

// Prośba o zgodę na przetwarzanie danych o zdrowiu (RODO art. 9).
// Checkbox NIGDY nie jest zaznaczony domyślnie – zgoda musi być świadoma i dobrowolna.
function HealthConsent({ onConsent, confirmLabel, onDecline, declineLabel, busy = false }: HealthConsentProps) {
    const { t } = useTranslation()
    const [checked, setChecked] = useState(false)

    return (
        <div className="health-consent" role="region" aria-label={t('consent.aria')}>
            <div className="health-consent-heading">
                <ShieldCheck size={20} />
                <strong>{t('consent.title')}</strong>
            </div>

            <div className="health-consent-text">
                <p>
                    {t('consent.intro')}
                </p>
                <ul>
                    <li>{t('consent.point1')}</li>
                    <li>
                        {t('consent.point2')}
                    </li>
                    <li>
                        {t('consent.point3')}
                    </li>
                </ul>
            </div>

            <label className="ui-checkbox">
                <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
                {t('consent.checkbox')}
            </label>

            <div className="health-consent-actions">
                {onDecline && declineLabel && (
                    <button type="button" className="ui-button-outline" onClick={onDecline} disabled={busy}>
                        {declineLabel}
                    </button>
                )}
                <button
                    type="button"
                    className="submit-button"
                    onClick={() => void onConsent()}
                    disabled={!checked || busy}
                    title={checked ? undefined : t('consent.checkFirst')}
                >
                    {busy ? t('common.wait') : confirmLabel}
                </button>
            </div>
        </div>
    )
}

export default HealthConsent
