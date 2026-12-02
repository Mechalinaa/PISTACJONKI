import type { ReactNode } from 'react'
import { Accessibility, Bell, Languages, Palette } from 'lucide-react'

import '../components/ui.css'
import './settings.css'

type SettingsPageProps = {
    accessibility: boolean
    setAccessibility: (value: boolean) => void
}

// Ustawienia aplikacji (nie konta – to jest w „Moje konto”).
// Działające opcje mają przełącznik; funkcje jeszcze niewdrożone są wyraźnie oznaczone.
function SettingsPage({ accessibility, setAccessibility }: SettingsPageProps) {
    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">GDAŃSKSIĘDZIEJE</span>
                    <h1>Ustawienia</h1>
                    <p>Dostosuj wygląd i działanie aplikacji na tym urządzeniu.</p>
                </div>
            </section>

            <div className="settings-list-cards">
                {/* DOSTĘPNOŚĆ – działa (ten sam tryb co przycisk „Dostępność” w górnym pasku) */}
                <SettingRow
                    icon={<Accessibility size={18} />}
                    title="Tryb dostępności"
                    description="Większy tekst i wyraźniejsze zaznaczenie aktywnego elementu. Zapamiętamy wybór na tym urządzeniu."
                >
                    <label className="ui-switch settings-switch">
                        <input
                            type="checkbox"
                            checked={accessibility}
                            onChange={(e) => setAccessibility(e.target.checked)}
                            aria-label="Tryb dostępności"
                        />
                        <span>{accessibility ? 'Włączony' : 'Wyłączony'}</span>
                    </label>
                </SettingRow>

                {/* MOTYW – aplikacja ma obecnie tylko jasny motyw */}
                <SettingRow
                    icon={<Palette size={18} />}
                    title="Motyw"
                    description="Obecnie aplikacja używa jasnego motywu. Tryb ciemny jest w przygotowaniu."
                >
                    <span className="settings-value">Jasny</span>
                    <span className="ui-badge amber">Ciemny wkrótce</span>
                </SettingRow>

                {/* JĘZYK – interfejs jest tylko po polsku */}
                <SettingRow
                    icon={<Languages size={18} />}
                    title="Język interfejsu"
                    description="Interfejs jest dostępny po polsku. Wersje angielska i ukraińska są w przygotowaniu."
                >
                    <span className="settings-value">Polski</span>
                    <span className="ui-badge amber">Więcej wkrótce</span>
                </SettingRow>

                {/* POWIADOMIENIA – brak obsługi w aplikacji i w API */}
                <SettingRow
                    icon={<Bell size={18} />}
                    title="Powiadomienia"
                    description="Przypomnienia o zapisanych wydarzeniach pojawią się w kolejnej wersji."
                >
                    <span className="ui-badge amber">W przygotowaniu</span>
                </SettingRow>
            </div>
        </div>
    )
}

function SettingRow({
    icon,
    title,
    description,
    children,
}: {
    icon: ReactNode
    title: string
    description: string
    children: ReactNode
}) {
    return (
        <section className="ui-card settings-row">
            <div className="settings-row-icon">{icon}</div>
            <div className="settings-row-text">
                <h2>{title}</h2>
                <p className="ui-muted">{description}</p>
            </div>
            <div className="settings-row-control">{children}</div>
        </section>
    )
}

export default SettingsPage
