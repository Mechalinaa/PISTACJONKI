package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Dane testowe plannera bez bazy: stały zegar (wt 1.12.2026, 10:00 w Warszawie) i budowniczy EventDto.
 * Punkty w okolicy Wrzeszcza; START to punkt startu w większości testów.
 */
final class PlannerFixtures {

    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T09:00:00Z"), ZoneId.of("UTC"));
    static final String DAY = "2026-12-01";
    static final StartLocation START = new StartLocation("Wrzeszcz", 54.380, 18.600);
    /** ok. 0,6 km od START - pieszo. */
    static final double[] NEAR = {54.385, 18.604};
    /** ok. 3 km od START - komunikacją. */
    static final double[] FAR = {54.356, 18.620};

    private PlannerFixtures() {
    }

    /** "12:30" -> 2026-12-01T12:30+01:00; pełny ISO zostaje bez zmian. */
    static OffsetDateTime at(String time) {
        return OffsetDateTime.parse(time.length() <= 5 ? DAY + "T" + time + ":00+01:00" : time);
    }

    static Ev ev(String id, String start, String end) {
        return new Ev(id, start, end);
    }

    /** Parametry przez prawdziwy normalizer (te same wartości domyślne co w API). */
    static PlanParams params(PlanRequest request) {
        return normalizer().normalize(request, START).params();
    }

    static PlanParams params(PlanRequest request, StartLocation start) {
        return normalizer().normalize(request, start).params();
    }

    static PlanRequestNormalizer normalizer() {
        return new PlanRequestNormalizer(CLOCK, WARSAW);
    }

    static PlanRequest window(String from, String to) {
        return PlanRequest.empty().withFrom(at(from)).withTo(at(to));
    }

    /** Budowniczy wydarzenia: domyślnie spotkanie, darmowe, ze znaną godziną, blisko startu. */
    static final class Ev {
        final String id;
        final String start;
        final String end;
        String title;
        String category = "spotkanie";
        List<String> tags = List.of();
        Double lat = NEAR[0];
        Double lng = NEAR[1];
        BigDecimal min = BigDecimal.ZERO;
        Boolean isFree = true;
        Boolean indoor;
        AccessibilityDto accessibility;
        AudienceDto audience;
        List<String> languages = List.of();
        boolean timeKnown = true;
        String seriesId;
        Boolean registration;
        String bookingUrl;
        String sourceCategory;
        EventDto.OpeningHoursDto openingHours;

        Ev(String id, String start, String end) {
            this.id = id;
            this.start = start;
            this.end = end;
            this.title = "Wydarzenie " + id;
        }

        Ev title(String value) { title = value; return this; }
        Ev category(String value) { category = value; return this; }
        Ev tags(String... value) { tags = List.of(value); return this; }
        Ev at(double[] point) { lat = point[0]; lng = point[1]; return this; }
        Ev noCoordinates() { lat = null; lng = null; return this; }
        Ev paid(int price) { min = BigDecimal.valueOf(price); isFree = false; return this; }
        Ev unknownPrice() { min = null; isFree = null; return this; }
        Ev indoor(Boolean value) { indoor = value; return this; }
        Ev wheelchair(Boolean value) {
            accessibility = new AccessibilityDto(value, null, null, null, null, null, null);
            return this;
        }
        Ev stepFree(Boolean value) {
            accessibility = new AccessibilityDto(null, null, null, null, value, null, null);
            return this;
        }
        Ev audience(AudienceDto value) { audience = value; return this; }
        Ev languages(String... value) { languages = List.of(value); return this; }
        Ev dateOnly() { timeKnown = false; return this; }
        Ev series(String value) { seriesId = value; return this; }
        Ev registration(String url) { registration = true; bookingUrl = url; return this; }
        Ev sourceCategory(String value) { sourceCategory = value; return this; }
        Ev signLanguage(Boolean value) {
            accessibility = new AccessibilityDto(null, null, null, null, null, value, null);
            return this;
        }
        /** Wystawa z godzinami otwarcia (v4): timeKnown=false, start/end = cały okres wystawy. */
        Ev openingHours(String from, String to, String... days) {
            timeKnown = false;
            openingHours = new EventDto.OpeningHoursDto(from, to, days.length == 0 ? null : List.of(days),
                    "godz. " + from + " - " + to);
            return this;
        }

        EventDto build() {
            return new EventDto(id, title, null, category, tags, PlannerFixtures.at(start),
                    end == null ? null : PlannerFixtures.at(end),
                    new EventDto.VenueDto("Miejsce " + id, "ul. Testowa 1", "Wrzeszcz", lat, lng),
                    new EventDto.PriceDto(min, min, "PLN", isFree, null),
                    indoor, audience, languages, accessibility, registration,
                    new EventDto.SourceDto("Test", "https://example.com"), "https://example.com/" + id,
                    OffsetDateTime.parse("2026-12-01T08:00:00+01:00"),
                    timeKnown, seriesId, null, sourceCategory, null, null, null, bookingUrl, openingHours);
        }
    }

    static List<EventDto> build(Ev... events) {
        return java.util.Arrays.stream(events).map(Ev::build).toList();
    }
}
