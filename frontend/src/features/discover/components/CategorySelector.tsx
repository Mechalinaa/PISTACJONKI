import { LayoutGrid } from 'lucide-react'

import type { EventCategory } from '../types/event'
import { ALL_CATEGORIES, getCategoryLabel } from '../utils/eventUtils'
import CategoryIcon from './CategoryIcon'

type CategorySelectorProps = {
    selected: string[]
    interests: EventCategory[] // kategorie z profilu – oznaczamy je kropką
    onChange: (selected: string[]) => void
}

// Szybkie przeglądanie kategorii. Można wybrać kilka; brak wyboru = wszystkie.
function CategorySelector({ selected, interests, onChange }: CategorySelectorProps) {
    const toggle = (category: string) => {
        onChange(
            selected.includes(category)
                ? selected.filter((item) => item !== category)
                : [...selected, category]
        )
    }

    return (
        <div className="discover-categories">
            <button
                type="button"
                className={`category-button ${selected.length === 0 ? 'selected' : ''}`}
                aria-pressed={selected.length === 0}
                onClick={() => onChange([])}
            >
                <LayoutGrid size={18} />
                Wszystkie
            </button>

            {ALL_CATEGORIES.map((category) => {
                const isSelected = selected.includes(category)
                const isInterest = interests.includes(category)

                return (
                    <button
                        type="button"
                        key={category}
                        className={`category-button ${isSelected ? 'selected' : ''}`}
                        aria-pressed={isSelected}
                        onClick={() => toggle(category)}
                        title={isInterest ? 'Jest w Twoich zainteresowaniach' : undefined}
                    >
                        <CategoryIcon category={category} size={18} />
                        {getCategoryLabel(category)}
                        {isInterest && <span className="discover-interest-dot" aria-hidden="true" />}
                    </button>
                )
            })}
        </div>
    )
}

export default CategorySelector
