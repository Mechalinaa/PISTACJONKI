package pl.smartapp.backend.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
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

        AudienceDto a = dto.audience();
        event.setAudience(a == null ? null : new Audience(a.ageMin(), a.familyFriendly(), a.seniorFriendly()));

        event.setLanguages(dto.languages().toArray(String[]::new));

        AccessibilityDto acc = dto.accessibility();
        event.setAccessibility(acc == null ? null : new Accessibility(
                acc.wheelchair(), acc.elevator(), acc.accessibleToilet(), acc.inductionLoop(), acc.stepFree()));

        event.setRegistrationRequired(dto.registrationRequired());
        event.setSource(new EventSource(dto.source().name(), dto.source().url()));
        event.setUrl(dto.url());
        event.setFetchedAt(dto.fetchedAt().toInstant());
        return event;
    }

    EventDto toDto(Event event) {
        Venue v = event.getVenue();
        Price p = event.getPrice();
        // Hibernate zwraca null dla @Embedded, gdy wszystkie kolumny są NULL.
        // Kontrakt wymaga obiektu z null-ami w środku, a nie null zamiast obiektu.
        Audience a = event.getAudience() != null ? event.getAudience() : new Audience(null, null, null);
        Accessibility acc = event.getAccessibility() != null
                ? event.getAccessibility()
                : new Accessibility(null, null, null, null, null);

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
                new AudienceDto(a.ageMin(), a.familyFriendly(), a.seniorFriendly()),
                List.of(event.getLanguages()),
                new AccessibilityDto(acc.wheelchair(), acc.elevator(), acc.accessibleToilet(),
                        acc.inductionLoop(), acc.stepFree()),
                event.getRegistrationRequired(),
                new SourceDto(event.getSource().name(), event.getSource().url()),
                event.getUrl(),
                toOffset(event.getFetchedAt())
        );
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
