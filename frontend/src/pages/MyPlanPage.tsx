import { useTranslation } from 'react-i18next'

function MyPlanPage() {
    const { t } = useTranslation()
    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">{t('myPlan.eyebrow')}</span>
                    <h1>{t('pages.myPlan')}</h1>
                    <p>{t('myPlan.intro')}</p>
                </div>
            </section>
        </div>
    )
}

export default MyPlanPage
