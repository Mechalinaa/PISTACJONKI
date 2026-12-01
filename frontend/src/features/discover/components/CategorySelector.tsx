import { LayoutGrid } from 'lucide-react'

import { ALL_CATEGORIES, getCategoryLabel } from '../utils/eventUtils'
import CategoryIcon from './CategoryIcon'

type CategorySelectorProps = {
    selected: string[]
    onChange: (selected: string[]) => void
}

// Szybkie przeglądanie kategorii (tylko tryb „Odkrywaj wszystko”). Można wybrać kilka; brak wyboru = wszystkie.
function CategorySelector({ selected, onChange }: CategorySelectorProps) {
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

                return (
                    <button
                        type="button"
                        key={category}
                        className={`category-button ${isSelected ? 'selected' : ''}`}
                        aria-pressed={isSelected}
                        onClick={() => toggle(category)}
                    >
                        <CategoryIcon category={category} size={18} />
                        {getCategoryLabel(category)}
                    </button>
                )
            })}
        </div>
    )
}

export default CategorySelector
