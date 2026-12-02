import { List, Map as MapIcon } from 'lucide-react'

import type { ViewMode } from '../types/event'
import { useTranslation } from 'react-i18next'

type ViewSwitcherProps = {
    view: ViewMode
    onChange: (view: ViewMode) => void
}

// Przełącznik widoku: Lista / Mapa
function ViewSwitcher({ view, onChange }: ViewSwitcherProps) {
    const { t } = useTranslation()
    return (
        <div className="discover-segmented small" role="group" aria-label={t('events.resultsView')}>
            <button
                type="button"
                className={view === 'list' ? 'active' : ''}
                aria-pressed={view === 'list'}
                onClick={() => onChange('list')}
            >
                <List size={15} />
                {t('events.list')}
            </button>

            <button
                type="button"
                className={view === 'map' ? 'active' : ''}
                aria-pressed={view === 'map'}
                onClick={() => onChange('map')}
            >
                <MapIcon size={15} />
                {t('pages.map')}
            </button>
        </div>
    )
}

export default ViewSwitcher
