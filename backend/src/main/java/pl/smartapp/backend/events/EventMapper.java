package pl.smartapp.backend.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.OpeningHoursDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;
import pl.smartapp.backend.events.dto.EventDto.SourceDto;
import pl.smartapp.backend.events.dto.EventDto.VenueDto;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Ręczny mapper encja <-> DTO.
 * Ręczny, a nie generowany (MapStruct), bo tu widać wprost, że żadne null nie zamienia się w false/0.
 */
@Component
class EventMapper {

    private static final String[] NO_GROUPS = new String[0];

    private final ZoneId zone;

    EventMapper(@Value("${app.time-zone}") ZoneId zone) {
        this.zone = zone;
    }

    /** DTO musi być wcześniej zwalidowane (patrz EventIngestService). */
    Event toEntity(EventDto dto) {
        Event event = new Event(dto.id());
        event.setSourceKey(sourceKeyOf(dto.id()));
        event.setTitle(dto.title());
        event.setDescription(dto.description());
        event.setCategory(EventCategory.fromValue(dto.category()));
        event.setTags(dto.tags().toArray(String[]::new));
        event.setStart(dto.start().toInstant());
        event.setEnd(dto.end() == null ? null : dto.end().toInstant());

        VenueDto v = dto.venue();
        event.setVenue(new Venue(v.name(), v.address(), v.district(), v.lat(), v.lng()));

        PriceDto p = dto.price();
        event.setPrice(new Price(p.min(), p.max(), p.currency(), p.isFree(), p.raw()));

        event.setIndoor(dto.indoor());
        event.setAudience(toAudience(dto.audience()));
        event.setLanguages(dto.languages().toArray(String[]::new));

        AccessibilityDto acc = dto.accessibility();
        event.setAccessibility(acc == null ? null : new Accessibility(
                acc.wheelchair(), acc.elevator(), acc.accessibleToilet(), acc.inductionLoop(), acc.stepFree(),
                acc.signLanguage(), acc.raw()));

        event.setRegistrationRequired(dto.registrationRequired());
        event.setSource(new EventSource(dto.source().name(), dto.source().url()));
        event.setUrl(dto.url());
        event.setFetchedAt(dto.fetchedAt().toInstant());

        // Brak pola timeKnown = dane w formacie v1 (mock_events.json), które zawsze mają prawdziwe godziny.
        // To NIE jest zgadywanie: w EVENT_SCHEMA.md pole jest wymagane, a v2 deklaruje, że mock v1 jest poprawny.
        // Jawne false ze źródła zawsze zostaje false.
        event.setTimeKnown(dto.timeKnown() == null || dto.timeKnown());
        event.setSeriesId(dto.seriesId());
        RawDto raw = dto.raw();
        event.setRaw(raw == null ? null : new RawText(raw.dateText(), raw.timeText()));
        event.setSourceCategory(dto.sourceCategory());
        event.setOrganizer(dto.organizer());
        event.setImageUrl(dto.imageUrl());
        event.setIsOnline(dto.isOnline());
        event.setBookingUrl(dto.bookingUrl());
        OpeningHoursDto oh = dto.openingHours();
        event.setOpeningHours(oh == null ? null
                : new OpeningHours(oh.from(), oh.to(), oh.days() == null ? null : List.copyOf(oh.days()), oh.text()));
        return event;
    }

    EventDto toDto(Event event) {
        Venue v = event.getVenue();
        Price p = event.getPrice();
        // Kontrakt wymaga obiektu z null-ami w środku, a nie null zamiast obiektu.
        // (Hibernate zwraca null dla całego @Embedded, gdy wszystkie jego kolumny są NULL.)
        Audience a = event.getAudience() != null ? event.getAudience() : new Audience(null, null, null, NO_GROUPS);
        Accessibility acc = event.getAccessibility() != null
                ? event.getAccessibility()
                : new Accessibility(null, null, null, null, null, null, null);
        RawText raw = event.getRaw() != null ? event.getRaw() : new RawText(null, null);

        return new EventDto(
                event.getId(),
                event.getTitle(),
                event.getDescription(),
                event.getCategory().value(),
                List.of(event.getTags()),
                toOffset(event.getStart()),
                toOffset(event.getEnd()),
                new VenueDto(v.name(), v.address(), v.district(), v.lat(), v.lng()),
                new PriceDto(p.min(), p.max(), p.currency(), p.isFree(), p.raw()),
                event.getIndoor(),
                new AudienceDto(a.ageMin(), a.familyFriendly(), a.seniorFriendly(),
                        a.groups() == null ? List.of() : List.of(a.groups())),
                List.of(event.getLanguages()),
                new AccessibilityDto(acc.wheelchair(), acc.elevator(), acc.accessibleToilet(),
                        acc.inductionLoop(), acc.stepFree(), acc.signLanguage(), acc.raw()),
                event.getRegistrationRequired(),
                new SourceDto(event.getSource().name(), event.getSource().url()),
                event.getUrl(),
                toOffset(event.getFetchedAt()),
                event.isTimeKnown(),
                event.getSeriesId(),
                new RawDto(raw.dateText(), raw.timeText()),
                event.getSourceCategory(),
                event.getOrganizer(),
                event.getImageUrl(),
                event.getIsOnline(),
                event.getBookingUrl(),
                toDto(event.getOpeningHours())
        );
    }

    /**
     * Kolumna audience_groups jest NOT NULL, więc obiekt Audience tworzymy zawsze - także gdy źródło
     * nie przysłało audience. Brak grup = [] ("źródło nie podaje"), pozostałe pola zostają null.
     */
    private static Audience toAudience(AudienceDto a) {
        if (a == null) {
            return new Audience(null, null, null, NO_GROUPS);
        }
        String[] groups = a.groups() == null ? NO_GROUPS : a.groups().toArray(String[]::new);
        return new Audience(a.ageMin(), a.familyFriendly(), a.seniorFriendly(), groups);
    }

    /** days null zostaje null ("źródło nie mówi, w które dni"), nie []. */
    private static OpeningHoursDto toDto(OpeningHours oh) {
        return oh == null ? null
                : new OpeningHoursDto(oh.from(), oh.to(), oh.days() == null ? null : List.copyOf(oh.days()), oh.text());
    }

    /** "gak-1234" -> "gak". */
    static String sourceKeyOf(String id) {
        int dash = id.indexOf('-');
        return dash > 0 ? id.substring(0, dash) : id;
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : instant.atZone(zone).toOffsetDateTime();
    }
}
