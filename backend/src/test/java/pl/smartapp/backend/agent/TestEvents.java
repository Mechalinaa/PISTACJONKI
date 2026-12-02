package pl.smartapp.backend.agent;

import pl.smartapp.backend.events.dto.EventDto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Minimalne EventDto do testów jednostkowych agenta (bez bazy). */
final class TestEvents {

    private TestEvents() {
    }

    static EventDto event(String id, String start, String end, boolean timeKnown) {
        return event(id, start, end, timeKnown, null, null);
    }

    static EventDto event(String id, String start, String end, boolean timeKnown, Double lat, Double lng) {
        return new EventDto(id, "Wydarzenie " + id, null, "spotkanie", List.of(),
                OffsetDateTime.parse(start), end == null ? null : OffsetDateTime.parse(end),
                new EventDto.VenueDto("Miejsce " + id, null, null, lat, lng),
                new EventDto.PriceDto(BigDecimal.ZERO, BigDecimal.ZERO, "PLN", true, null),
                null, null, List.of(), null, null,
                new EventDto.SourceDto("Test", "https://example.com"), "https://example.com/" + id,
                OffsetDateTime.parse("2026-12-01T08:00:00+01:00"),
                timeKnown, null, null, null, null, null, null, null, null);
    }

    static EventDto withRaw(EventDto e, EventDto.RawDto raw) {
        return new EventDto(e.id(), e.title(), e.description(), e.category(), e.tags(), e.start(), e.end(), e.venue(),
                e.price(), e.indoor(), e.audience(), e.languages(), e.accessibility(), e.registrationRequired(),
                e.source(), e.url(), e.fetchedAt(), e.timeKnown(), e.seriesId(), raw, e.sourceCategory(),
                e.organizer(), e.imageUrl(), e.isOnline(), e.bookingUrl(), e.openingHours());
    }
}
