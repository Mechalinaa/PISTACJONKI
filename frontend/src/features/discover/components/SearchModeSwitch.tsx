import { Compass, Sparkles } from 'lucide-react'

import type { SearchMode } from '../types/event'

type SearchModeSwitchProps = {
    mode: SearchMode
    onChange: (mode: SearchMode) => void
}

// Przełącznik „Dopasuj do mnie” / „Odkrywaj wszystko”
function SearchModeSwitch({ mode, onChange }: SearchModeSwitchProps) {
    return (
        <div className="discover-segmented" role="group" aria-label="Tryb wyszukiwania">
            <button
                type="button"
                className={mode === 'match' ? 'active' : ''}
                aria-pressed={mode === 'match'}
                onClick={() => onChange('match')}
                title="Wydarzenia z kategorii, które lubisz Ty lub Twoja grupa"
            >
                <Sparkles size={16} />
                Dopasuj do mnie
            </button>

            <button
                type="button"
                className={mode === 'all' ? 'active' : ''}
                aria-pressed={mode === 'all'}
                onClick={() => onChange('all')}
                title="Wszystkie wydarzenia mieszczące się w czasie i budżecie"
            >
                <Compass size={16} />
                Odkrywaj wszystko
            </button>
        </div>
    )
}

export default SearchModeSwitch
