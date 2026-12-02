package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.OpeningHoursDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;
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

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-12-01T18:00:00+01:00");

    private final EventMapper mapper = new EventMapper(ZoneId.of("Europe/Warsaw"));

    @Test
    void preservesNullsInBothDirections() {
        EventDto input = minimalEvent(START);

        Event entity = mapper.toEntity(input);
        assertThat(entity.getIndoor()).isNull();
        assertThat(entity.getPrice().isFree()).isNull();
        assertThat(entity.getPrice().min()).isNull();
        assertThat(entity.getRegistrationRequired()).isNull();
        assertThat(entity.getIsOnline()).isNull();

        EventDto output = mapper.toDto(entity);
        assertThat(output.indoor()).isNull();
        assertThat(output.registrationRequired()).isNull();
        assertThat(output.end()).isNull();
        assertThat(output.price()).isEqualTo(new PriceDto(null, null, "PLN", null, null));
        assertThat(output.venue()).isEqualTo(new VenueDto("Biblioteka", null, null, null, null));
        assertThat(output.isOnline()).isNull();
        assertThat(output.seriesId()).isNull();
        assertThat(output.organizer()).isNull();
        assertThat(output.bookingUrl()).isNull();
    }

    @Test
    void missingNestedObjectsBecomeObjectsWithNulls() {
        // Tak wygląda encja wczytana z bazy, gdy wszystkie kolumny audience_* są NULL:
        // Hibernate ustawia cały @Embedded na null. W API ma być obiekt z null-ami, nie null.
        Event entity = mapper.toEntity(minimalEvent(START));
        entity.setAudience(null);
        entity.setAccessibility(null);
        entity.setRaw(null);

        EventDto output = mapper.toDto(entity);

        assertThat(output.audience()).isEqualTo(new AudienceDto(null, null, null, List.of()));
        assertThat(output.accessibility())
                .isEqualTo(new AccessibilityDto(null, null, null, null, null, null, null));
        assertThat(output.raw()).isEqualTo(new RawDto(null, null));
    }

    @Test
    void v1EventWithoutTimeKnownAndGroupsGetsContractDefaults() {
        // Dane v1 (mock_events.json) nie mają timeKnown ani audience.groups.
        Event entity = mapper.toEntity(minimalEvent(START));

        assertThat(entity.isTimeKnown()).isTrue();
        assertThat(entity.getAudience().groups()).isEmpty();

        EventDto output = mapper.toDto(entity);
        assertThat(output.timeKnown()).isTrue();
        assertThat(output.audience().groups()).isEmpty();
    }

    @Test
    void v3FieldsSurviveRoundTrip() {
        EventDto input = withV3Fields(minimalEvent(START));

        EventDto output = mapper.toDto(mapper.toEntity(input));

        assertThat(output.timeKnown()).isFalse(); // jawne false ze źródła nie może zamienić się w true
        assertThat(output.seriesId()).isEqualTo("test-seria");
        assertThat(output.raw()).isEqualTo(new RawDto("04 marzec - 16 grudzień", "18:00-20:00"));
        assertThat(output.sourceCategory()).isEqualTo("warsztat");
        assertThat(output.organizer()).isEqualTo("GAK Projektornia");
        assertThat(output.imageUrl()).isEqualTo("https://example.com/img.jpg");
        assertThat(output.isOnline()).isFalse();
        assertThat(output.bookingUrl()).isEqualTo("https://example.com/zapisy");
        assertThat(output.audience()).isEqualTo(new AudienceDto(null, null, null, List.of("dorosli", "seniorzy")));
        assertThat(output.accessibility())
                .isEqualTo(new AccessibilityDto(null, null, null, null, null, true, "tłumacz PJM"));
    }

    @Test
    void openingHoursSurviveRoundTripWithDaysOrNullDays() {
        OpeningHoursDto weekdays = new OpeningHoursDto("12:00", "20:00", List.of("mon", "tue", "wed", "thu", "fri"),
                "Wystawa czynna: od poniedziałku do piątku, godz. 12:00–20:00");
        Event entity = mapper.toEntity(withOpeningHours(minimalEvent(START), weekdays));
        assertThat(entity.getOpeningHours()).isEqualTo(new OpeningHours("12:00", "20:00",
                List.of("mon", "tue", "wed", "thu", "fri"), "Wystawa czynna: od poniedziałku do piątku, godz. 12:00–20:00"));
        assertThat(mapper.toDto(entity).openingHours()).isEqualTo(weekdays);

        // days: null = "źródło nie mówi, w które dni" - nie może zamienić się w [] ani w "codziennie".
        OpeningHoursDto unknownDays = new OpeningHoursDto("10:00", "17:00", null, "godz. 10:00 - 17:00");
        EventDto output = mapper.toDto(mapper.toEntity(withOpeningHours(minimalEvent(START), unknownDays)));
        assertThat(output.openingHours()).isEqualTo(unknownDays);
        assertThat(output.openingHours().days()).isNull();
    }

    @Test
    void missingOpeningHoursStayNull() {
        Event entity = mapper.toEntity(minimalEvent(START));
        assertThat(entity.getOpeningHours()).isNull();
        assertThat(mapper.toDto(entity).openingHours()).isNull();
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

    /** Wydarzenie z samymi wymaganymi polami w formacie v1 - wszystko opcjonalne jest null. */
    private static EventDto minimalEvent(OffsetDateTime start) {
        return new EventDto(
                "test-1", "Spotkanie", null, "spotkanie", List.of(), start, null,
                new VenueDto("Biblioteka", null, null, null, null),
                new PriceDto(null, null, "PLN", null, null),
                null, null, List.of("pl"), null, null,
                new SourceDto("Źródło testowe", "https://example.com"),
                "https://example.com/event/1",
                OffsetDateTime.parse("2026-12-01T08:00:00+01:00"),
                null, null, null, null, null, null, null, null, null);
    }

    /** Kopia wydarzenia z wypełnionymi polami v2/v3. */
    private static EventDto withV3Fields(EventDto e) {
        return new EventDto(
                e.id(), e.title(), e.description(), e.category(), e.tags(), e.start(), e.end(),
                e.venue(), e.price(), e.indoor(),
                new AudienceDto(null, null, null, List.of("dorosli", "seniorzy")),
                e.languages(),
                new AccessibilityDto(null, null, null, null, null, true, "tłumacz PJM"),
                e.registrationRequired(), e.source(), e.url(), e.fetchedAt(),
                false, "test-seria", new RawDto("04 marzec - 16 grudzień", "18:00-20:00"),
                "warsztat", "GAK Projektornia", "https://example.com/img.jpg", false,
                "https://example.com/zapisy", null);
    }

    /** Kopia wydarzenia z godzinami otwarcia (v4). */
    private static EventDto withOpeningHours(EventDto e, OpeningHoursDto openingHours) {
        return new EventDto(
                e.id(), e.title(), e.description(), "wystawa", e.tags(), e.start(), e.end(),
                e.venue(), e.price(), e.indoor(), e.audience(), e.languages(), e.accessibility(),
                e.registrationRequired(), e.source(), e.url(), e.fetchedAt(),
                false, null, null, null, null, null, null, null, openingHours);
    }
}
