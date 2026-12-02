import { useTranslation } from 'react-i18next'

function SavedPage() {
    const { t } = useTranslation()
    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">GDAŃSKSIĘDZIEJE</span>
                    <h1>{t('saved.title')}</h1>
                    <p>{t('saved.intro')}</p>
                </div>
            </section>
        </div>
    )
}

export default SavedPage
