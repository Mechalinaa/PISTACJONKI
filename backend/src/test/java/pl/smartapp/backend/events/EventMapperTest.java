package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.SourceDto;
import pl.smartapp.backend.events.dto.EventDto.VenueDto;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test jednostkowy (bez Springa i bazy) - najważniejsza zasada projektu: null musi przejść bez zmian.
 */
class EventMapperTest {

    private final EventMapper mapper = new EventMapper(ZoneId.of("Europe/Warsaw"));

    @Test
    void preservesNullsInBothDirections() {
        EventDto input = minimalEvent(OffsetDateTime.parse("2026-12-01T18:00:00+01:00"));

        Event entity = mapper.toEntity(input);
        assertThat(entity.getIndoor()).isNull();
        assertThat(entity.getPrice().isFree()).isNull();
        assertThat(entity.getPrice().min()).isNull();
        assertThat(entity.getRegistrationRequired()).isNull();

        EventDto output = mapper.toDto(entity);
        assertThat(output.indoor()).isNull();
        assertThat(output.registrationRequired()).isNull();
        assertThat(output.end()).isNull();
        assertThat(output.price()).isEqualTo(new PriceDto(null, null, "PLN", null, null));
        assertThat(output.venue()).isEqualTo(new VenueDto("Biblioteka", null, null, null, null));
    }

    @Test
    void missingNestedObjectsBecomeObjectsWithNulls() {
        // Tak wygląda encja wczytana z bazy, gdy wszystkie kolumny audience_* są NULL:
        // Hibernate ustawia cały @Embedded na null. W API ma być obiekt z null-ami, nie null.
        Event entity = mapper.toEntity(minimalEvent(OffsetDateTime.parse("2026-12-01T18:00:00+01:00")));
        entity.setAudience(null);
        entity.setAccessibility(null);

        EventDto output = mapper.toDto(entity);

        assertThat(output.audience()).isEqualTo(new AudienceDto(null, null, null));
        assertThat(output.accessibility()).isEqualTo(new AccessibilityDto(null, null, null, null, null));
    }

    @Test
    void returnsDatesInWarsawTimeZone() {
        // Ten sam moment zapisany w UTC wraca z offsetem Polski: +01:00 zimą, +02:00 latem.
        EventDto winter = mapper.toDto(mapper.toEntity(minimalEvent(OffsetDateTime.parse("2026-12-01T17:00:00Z"))));
        EventDto summer = mapper.toDto(mapper.toEntity(minimalEvent(OffsetDateTime.parse("2026-07-01T17:00:00Z"))));

        assertThat(winter.start()).isEqualTo(OffsetDateTime.parse("2026-12-01T18:00:00+01:00"));
        assertThat(summer.start()).isEqualTo(OffsetDateTime.parse("2026-07-01T19:00:00+02:00"));
    }

    @Test
    void sourceKeyIsIdPrefix() {
        assertThat(EventMapper.sourceKeyOf("gak-1234")).isEqualTo("gak");
        assertThat(EventMapper.sourceKeyOf("mock-001")).isEqualTo("mock");
        assertThat(EventMapper.sourceKeyOf("trojmiasto-abc-12")).isEqualTo("trojmiasto");
    }

    /** Wydarzenie z samymi wymaganymi polami - wszystko opcjonalne jest null. */
    private static EventDto minimalEvent(OffsetDateTime start) {
        return new EventDto(
                "test-1", "Spotkanie", null, "spotkanie", List.of(), start, null,
                new VenueDto("Biblioteka", null, null, null, null),
                new PriceDto(null, null, "PLN", null, null),
                null, null, List.of("pl"), null, null,
                new SourceDto("Źródło testowe", "https://example.com"),
                "https://example.com/event/1",
                OffsetDateTime.parse("2026-12-01T08:00:00+01:00"));
    }
}
