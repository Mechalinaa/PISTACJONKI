import {
    BookOpen,
    Clapperboard,
    Drama,
    Dumbbell,
    Footprints,
    Frame,
    GraduationCap,
    MessagesSquare,
    Music2,
    Palette,
    PersonStanding,
    Shapes,
} from 'lucide-react'
import type { LucideIcon } from 'lucide-react'

import type { EventCategory } from '../types/event'

// Ikona Lucide dla każdej kategorii z backendu
const CATEGORY_ICONS: Record<EventCategory, LucideIcon> = {
    muzyka: Music2,
    teatr: Drama,
    film: Clapperboard,
    wystawa: Frame,
    warsztaty: Palette,
    sport: Dumbbell,
    spacer: Footprints,
    spotkanie: MessagesSquare,
    nauka: GraduationCap,
    taniec: PersonStanding,
    literatura: BookOpen,
    inne: Shapes,
}

type CategoryIconProps = {
    category: string
    size?: number
    strokeWidth?: number
}

// Użycie: <CategoryIcon category="muzyka" size={18} />
function CategoryIcon({ category, size = 18, strokeWidth }: CategoryIconProps) {
    const Icon = CATEGORY_ICONS[category as EventCategory] ?? Shapes
    return <Icon size={size} strokeWidth={strokeWidth} />
}

export default CategoryIcon
