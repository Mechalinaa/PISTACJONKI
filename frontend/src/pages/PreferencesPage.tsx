import { Info, SlidersHorizontal } from 'lucide-react'

import { useAuth } from '../features/auth/useAuth'
import ProfilesTab from '../features/profiles/components/ProfilesTab'

import '../features/profiles/profiles.css'

// Zakładka „Preferencje” (tylko po zalogowaniu).
// Preferencje = profil własny z backendu (GET/PUT /api/me/profile): zainteresowania, potrzeby,
// preferencje, budżet i języki. Edycja w istniejącym formularzu profilu (ProfileForm);
// „Anuluj” w formularzu przywraca wartości zapisane na serwerze.
function PreferencesPage() {
    const { status } = useAuth()

    return (
        <div className="dashboard">
            <section className="welcome-section">
                <div>
                    <span className="eyebrow">
                        <SlidersHorizontal size={15} />
                        PREFERENCJE
                    </span>
                    <h1>Twoje preferencje</h1>
                    <p>
                        To, co lubisz i czego potrzebujesz. Na tej podstawie w zakładce Odkrywaj pokazujemy
                        wydarzenia dopasowane do Ciebie.
                    </p>
                </div>
            </section>

            {status === 'authenticated' && (
                <>
                    <ProfilesTab section="self" />

                    <div className="ui-alert info preferences-note" role="note">
                        <Info size={17} />
                        <span>
                            Filtry ustawiane w wyszukiwarce działają tylko na bieżące wyszukiwanie i nie zmieniają
                            zapisanych preferencji. Preferencje zmieniasz wyłącznie tutaj.
                        </span>
                    </div>
                </>
            )}
        </div>
    )
}

export default PreferencesPage
