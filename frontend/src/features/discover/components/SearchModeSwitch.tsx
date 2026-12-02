import { Compass, Sparkles } from 'lucide-react'

import type { SearchMode } from '../types/event'
import { useTranslation } from 'react-i18next'

type SearchModeSwitchProps = {
    mode: SearchMode
    onChange: (mode: SearchMode) => void
}

// Przełącznik „Dopasuj do mnie” / „Odkrywaj wszystko”
function SearchModeSwitch({ mode, onChange }: SearchModeSwitchProps) {
    const { t } = useTranslation()
    return (
        <div className="discover-segmented" role="group" aria-label={t('search.modeAria')}>
            <button
                type="button"
                className={mode === 'match' ? 'active' : ''}
                aria-pressed={mode === 'match'}
                onClick={() => onChange('match')}
                title={t('search.matchHint')}
            >
                <Sparkles size={16} />
                {t('search.matchMe')}
            </button>

            <button
                type="button"
                className={mode === 'all' ? 'active' : ''}
                aria-pressed={mode === 'all'}
                onClick={() => onChange('all')}
                title={t('search.allHint')}
            >
                <Compass size={16} />
                {t('search.discoverAll')}
            </button>
        </div>
    )
}

export default SearchModeSwitch
