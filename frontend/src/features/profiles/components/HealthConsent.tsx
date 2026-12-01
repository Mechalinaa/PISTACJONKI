import { useState } from 'react'
import { ShieldCheck } from 'lucide-react'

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
    const [checked, setChecked] = useState(false)

    return (
        <div className="health-consent" role="region" aria-label="Zgoda na dane o zdrowiu">
            <div className="health-consent-heading">
                <ShieldCheck size={20} />
                <strong>Potrzebujemy Twojej zgody</strong>
            </div>

            <div className="health-consent-text">
                <p>
                    Potrzeby i ograniczenia (np. poruszanie się na wózku, pętla indukcyjna, dieta) to dane
                    o zdrowiu, które prawo (RODO, art. 9) szczególnie chroni.
                </p>
                <ul>
                    <li>Używamy ich wyłącznie do dopasowania wydarzeń do Ciebie i Twoich bliskich.</li>
                    <li>
                        Twoje potrzeby inni członkowie grup zobaczą tylko wtedy, gdy sam(a) na to pozwolisz.
                        Potrzeby podopiecznych widzą członkowie grup, do których ich dodasz.
                    </li>
                    <li>
                        Zgoda jest dobrowolna. Możesz ją wycofać w każdej chwili w ustawieniach konta –
                        usuniemy wtedy wszystkie zapisane potrzeby z Twojego profilu i profili podopiecznych.
                    </li>
                </ul>
            </div>

            <label className="ui-checkbox">
                <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
                Wyrażam zgodę na przetwarzanie danych o zdrowiu moich i moich podopiecznych w celu
                dopasowania wydarzeń.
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
                    title={checked ? undefined : 'Najpierw zaznacz zgodę'}
                >
                    {busy ? 'Chwileczkę…' : confirmLabel}
                </button>
            </div>
        </div>
    )
}

export default HealthConsent
