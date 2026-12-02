import { useTranslation } from 'react-i18next'

import { LANGUAGES, setLanguage, useLanguage } from '../i18n'
import type { AppLanguage } from '../i18n'

// Przełącznik PL / EN w prawym górnym rogu (segmented control).
// Zmiana jest natychmiastowa (bez przeładowania), zapisywana w localStorage.
function LanguageToggle() {
    const { t } = useTranslation()
    const current = useLanguage()

    return (
        <div className="language-toggle" role="group" aria-label={t('language.label')}>
            {LANGUAGES.map((language: AppLanguage) => {
                const active = language === current
                return (
                    <button
                        key={language}
                        type="button"
                        className={`language-option ${active ? 'active' : ''}`}
                        aria-pressed={active}
                        lang={language}
                        title={t(`language.names.${language}`)}
                        onClick={() => setLanguage(language)}
                    >
                        {language.toUpperCase()}
                    </button>
                )
            })}
        </div>
    )
}

export default LanguageToggle
