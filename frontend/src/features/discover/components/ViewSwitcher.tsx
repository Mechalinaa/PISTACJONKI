import { List, Map as MapIcon } from 'lucide-react'

import type { ViewMode } from '../types/event'

type ViewSwitcherProps = {
    view: ViewMode
    onChange: (view: ViewMode) => void
}

// Przełącznik widoku: Lista / Mapa
function ViewSwitcher({ view, onChange }: ViewSwitcherProps) {
    return (
        <div className="discover-segmented small" role="group" aria-label="Widok wyników">
            <button
                type="button"
                className={view === 'list' ? 'active' : ''}
                aria-pressed={view === 'list'}
                onClick={() => onChange('list')}
            >
                <List size={15} />
                Lista
            </button>

            <button
                type="button"
                className={view === 'map' ? 'active' : ''}
                aria-pressed={view === 'map'}
                onClick={() => onChange('map')}
            >
                <MapIcon size={15} />
                Mapa
            </button>
        </div>
    )
}

export default ViewSwitcher
