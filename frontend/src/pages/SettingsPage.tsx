import type { ReactNode } from 'react'
import { Accessibility, Bell, Languages, Palette } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import LanguageToggle from '../layout/LanguageToggle'

import '../components/ui.css'
import './settings.css'

type SettingsPageProps = {
    accessibility: boolean
    setAccessibility: (value: boolean) => void
}

// Ustawienia aplikacji (nie konta – to jest w „Moje konto”).
// Działające opcje mają przełącznik; funkcje jeszcze niewdrożone są wyraźnie oznaczone.
function SettingsPage({ accessibility, setAccessibility }: SettingsPageProps) {
    const { t } = useTranslation()
    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">GDAŃSKSIĘDZIEJE</span>
                    <h1>{t('pages.settings')}</h1>
                    <p>{t('settings.intro')}</p>
                </div>
            </section>

            <div className="settings-list-cards">
                {/* DOSTĘPNOŚĆ – działa (ten sam tryb co przycisk „Dostępność” w górnym pasku) */}
                <SettingRow
                    icon={<Accessibility size={18} />}
                    title={t('settings.a11y.title')}
                    description={t('settings.a11y.description')}
                >
                    <label className="ui-switch settings-switch">
                        <input
                            type="checkbox"
                            checked={accessibility}
                            onChange={(e) => setAccessibility(e.target.checked)}
                            aria-label={t('settings.a11y.title')}
                        />
                        <span>{accessibility ? t('settings.on') : t('settings.off')}</span>
                    </label>
                </SettingRow>

                {/* MOTYW – aplikacja ma obecnie tylko jasny motyw */}
                <SettingRow
                    icon={<Palette size={18} />}
                    title={t('settings.theme.title')}
                    description={t('settings.theme.description')}
                >
                    <span className="settings-value">{t('settings.theme.light')}</span>
                    <span className="ui-badge amber">{t('settings.theme.darkSoon')}</span>
                </SettingRow>

                {/* JĘZYK – ten sam przełącznik PL / EN co w górnym pasku */}
                <SettingRow
                    icon={<Languages size={18} />}
                    title={t('language.label')}
                    description={t('settings.language.description')}
                >
                    <LanguageToggle />
                </SettingRow>

                {/* POWIADOMIENIA – brak obsługi w aplikacji i w API */}
                <SettingRow
                    icon={<Bell size={18} />}
                    title={t('settings.notifications.title')}
                    description={t('settings.notifications.description')}
                >
                    <span className="ui-badge amber">{t('settings.notifications.soon')}</span>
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
