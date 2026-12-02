import { Map as MapIcon, MessageCircle, Search } from 'lucide-react'

import CategoryIcon from '../features/discover/components/CategoryIcon'
import { ALL_CATEGORIES, getCategoryLabel } from '../features/discover/utils/eventUtils'
import { openVoiceAssistant } from '../features/voice/voiceEvents'
import { useTranslation } from 'react-i18next'

import './home.css'

type HomePageProps = {
    onSearch: () => void
    onMap: () => void
    onCategory: (category: string) => void
}

// Strona główna gościa: Szukaj wydarzeń, Porozmawiaj z agentem, Mapa, a pod nimi Odkrywaj (kategorie).
function HomePage({ onSearch, onMap, onCategory }: HomePageProps) {
    const { t } = useTranslation()
    return (
        <div className="dashboard home-page">
            <h1 className="visually-hidden">{t('home.title')}</h1>

            <div className="home-actions">
                <button type="button" className="home-action" onClick={onSearch}>
                    <Search size={34} aria-hidden="true" />
                    <span>{t('home.searchEvents')}</span>
                </button>
                <button type="button" className="home-action agent" onClick={() => openVoiceAssistant()} aria-haspopup="dialog">
                    <MessageCircle size={34} aria-hidden="true" />
                    <span>{t('nav.talkToAgent')}</span>
                </button>
                <button type="button" className="home-action" onClick={onMap}>
                    <MapIcon size={34} aria-hidden="true" />
                    <span>{t('pages.map')}</span>
                </button>
            </div>

            <section className="home-discover" aria-labelledby="home-discover-title">
                <h2 id="home-discover-title">{t('pages.discover')}</h2>
                <ul className="home-categories">
                    {ALL_CATEGORIES.map((category) => (
                        <li key={category}>
                            <button type="button" className="home-category" onClick={() => onCategory(category)}>
                                <CategoryIcon category={category} size={36} />
                                <span>{getCategoryLabel(category)}</span>
                            </button>
                        </li>
                    ))}
                </ul>
            </section>
        </div>
    )
}

export default HomePage
