package pl.smartapp.backend.districts;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.districts.DistrictCatalog.Place;
import pl.smartapp.backend.districts.DistrictResolver.Match;
import pl.smartapp.backend.districts.DistrictResolver.NoMatch;
import pl.smartapp.backend.districts.DistrictResolver.Resolution;

import static org.assertj.core.api.Assertions.assertThat;

/** Słownik z prawdziwego pliku zasobu - test pilnuje też, że plik się wczytuje. */
class DistrictResolverTest {

    private static final DistrictCatalog CATALOG = new DistrictCatalog();
    private final DistrictResolver resolver = new DistrictResolver(CATALOG);

    @Test
    void catalogHasAllOfficialDistrictsWithCoordinatesInGdansk() {
        assertThat(CATALOG.districts()).hasSize(34);
        assertThat(CATALOG.districts()).allSatisfy(d -> {
            assertThat(d.lat()).isBetween(54.27, 54.45);
            assertThat(d.lng()).isBetween(18.42, 18.95);
        });
        assertThat(CATALOG.source()).contains("OpenStreetMap").contains("2026-12-01");
    }

    @Test
    void exactNameIgnoresCaseAndPolishCharacters() {
        assertThat(label("Przymorze Wielkie")).isEqualTo("Przymorze Wielkie");
        assertThat(label("przymorze wielkie")).isEqualTo("Przymorze Wielkie");
        assertThat(label("SRODMIESCIE")).isEqualTo("Śródmieście");
        assertThat(label("zaspa mlyniec")).isEqualTo("Zaspa-Młyniec");
        assertThat(label("  Brzeźno ")).isEqualTo("Brzeźno");
    }

    @Test
    void groupAliasCoversBothDistrictsAndUsesMidpointOfRealCentres() {
        Match zaspa = (Match) resolver.resolve("zaspa");

        assertThat(zaspa.label()).isEqualTo("Zaspa");
        assertThat(zaspa.places()).extracting(Place::id).containsExactly("zaspa-mlyniec", "zaspa-rozstaje");
        double expectedLat = (zaspa.places().get(0).lat() + zaspa.places().get(1).lat()) / 2;
        assertThat(zaspa.lat()).isEqualTo(expectedLat);

        assertThat(((Match) resolver.resolve("Wrzeszcz")).places()).extracting(Place::id)
                .containsExactly("wrzeszcz-gorny", "wrzeszcz-dolny");
        assertThat(((Match) resolver.resolve("Przymorze")).places()).hasSize(2);
    }

    @Test
    void colloquialAliases() {
        assertThat(label("Morena")).isEqualTo("Piecki-Migowo");
        assertThat(label("Stare Miasto")).isEqualTo("Śródmieście");
        assertThat(label("starówka")).isEqualTo("Śródmieście");
        assertThat(label("centrum")).isEqualTo("Śródmieście");
        assertThat(label("orunia")).isEqualTo("Orunia-Św. Wojciech-Lipce");
        assertThat(label("Gdańsk Oliwa")).isEqualTo("Oliwa"); // przedrostek miasta odcinamy
    }

    @Test
    void transportHubs() {
        assertThat(label("dworzec")).isEqualTo("Gdańsk Główny");
        assertThat(label("Wrzeszcz PKP")).isEqualTo("Gdańsk Wrzeszcz (PKP/SKM)");
        assertThat(label("brama wyzynna")).isEqualTo("Brama Wyżynna");
    }

    @Test
    void unknownDistrictGivesSuggestionsInsteadOfGuessing() {
        Resolution typo = resolver.resolve("Zaspie"); // odmiana: "na Zaspie"
        assertThat(typo).isInstanceOf(NoMatch.class);
        assertThat(((NoMatch) typo).suggestions()).first().isEqualTo("Zaspa");

        Resolution oliwa = resolver.resolve("Oliwaa");
        assertThat(((NoMatch) oliwa).suggestions()).contains("Oliwa");

        Resolution nothing = resolver.resolve("Warszawa");
        assertThat(((NoMatch) nothing).suggestions()).isEmpty();

        assertThat(resolver.resolve("")).isInstanceOf(NoMatch.class);
    }

    private String label(String text) {
        Resolution resolution = resolver.resolve(text);
        assertThat(resolution).as("dopasowanie dla '%s'", text).isInstanceOf(Match.class);
        return ((Match) resolution).label();
    }
}
