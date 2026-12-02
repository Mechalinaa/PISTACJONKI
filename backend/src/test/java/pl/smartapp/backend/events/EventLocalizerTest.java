package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Tłumaczymy tylko treść opisową – nazwy własne, kody i identyfikatory zostają bez zmian. */
class EventLocalizerTest {

    private static final EventDto EVENT = new EventDto("gak-1", "Koncert w Starym Maneżu", "Zapraszamy na koncert.",
            "muzyka", List.of("koncerty"), OffsetDateTime.parse("2026-12-05T18:00:00+01:00"), null,
            new EventDto.VenueDto("Europejskie Centrum Solidarności", "pl. Solidarności 1", "Śródmieście", 54.36, 18.65),
            new EventDto.PriceDto(BigDecimal.TEN, null, "PLN", false, "bilety w kasie"),
            true, null, List.of("pl"), null, null, new EventDto.SourceDto("GAK", "https://gak.gda.pl"),
            "https://gak.gda.pl/1", OffsetDateTime.parse("2026-12-01T08:00:00+01:00"),
            true, null, null, "koncerty", "Gdański Archipelag Kultury", null, null, null);

    @Test
    void translatesDescriptiveFieldsOnly() {
        Map<String, String> found = Map.of(
                "Zapraszamy na koncert.", "We invite you to a concert.",
                "bilety w kasie", "tickets at the box office",
                "koncerty", "concerts");

        EventDto localized = EventLocalizer.apply(EVENT, found);

        assertThat(localized.description()).isEqualTo("We invite you to a concert.");
        assertThat(localized.price().raw()).isEqualTo("tickets at the box office");
        assertThat(localized.sourceCategory()).isEqualTo("concerts");
        // bez zmian: id, tytuł, miejsce, organizator, kody, tagi, cena
        assertThat(localized.id()).isEqualTo("gak-1");
        assertThat(localized.title()).isEqualTo("Koncert w Starym Maneżu");
        assertThat(localized.venue()).isEqualTo(EVENT.venue());
        assertThat(localized.organizer()).isEqualTo("Gdański Archipelag Kultury");
        assertThat(localized.category()).isEqualTo("muzyka");
        assertThat(localized.tags()).containsExactly("koncerty");
        assertThat(localized.price().min()).isEqualTo(BigDecimal.TEN);
    }

    @Test
    void textsToTranslateNeverIncludeTitleOrVenue() {
        assertThat(EventLocalizer.texts(List.of(EVENT)))
                .doesNotContain("Koncert w Starym Maneżu", "Europejskie Centrum Solidarności", "Gdański Archipelag Kultury")
                .contains("Zapraszamy na koncert.", "bilety w kasie");
    }

    @Test
    void withoutTranslationsEventIsReturnedUnchanged() {
        assertThat(EventLocalizer.apply(EVENT, Map.of())).isSameAs(EVENT);
    }
}
