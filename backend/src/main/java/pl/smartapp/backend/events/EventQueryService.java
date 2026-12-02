package pl.smartapp.backend.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Publiczne API modułu events do odczytu.
 * Z tego serwisu (a nie z repozytorium) korzystają kontroler i w przyszłości inne moduły
 * (plans, recommendations), więc dostają gotowe DTO zgodne z EVENT_SCHEMA.md.
 *
 * Przepływ search():
 *  1. brak from i to -> okno = dziś [00:00, jutro 00:00) w strefie app.time-zone;
 *  2. zapytanie z filtrami;
 *  3. pusto, a okno ma koniec (to) -> zastępstwo: najbliższy dzień po oknie (nie w przeszłości),
 *     w którym są wydarzenia spełniające POZOSTAŁE filtry; te wydarzenia mają fallback = true;
 *  4. distanceKm, gdy podano punkt lat/lng.
 */
@Service
@Transactional(readOnly = true)
public class EventQueryService {

    private static final Sort DEFAULT_SORT = Sort.by("start", "id");

    private final EventRepository repository;
    private final EventMapper mapper;
    private final Clock clock;
    private final ZoneId zone;

    EventQueryService(EventRepository repository, EventMapper mapper, Clock clock,
                      @Value("${app.time-zone}") ZoneId zone) {
        this.repository = repository;
        this.mapper = mapper;
        this.clock = clock;
        this.zone = zone;
    }

    public List<EventSearchResultDto> search(EventFilter filter) {
        return search(filter, clock.instant());
    }

    /**
     * Wersja z jawnym "teraz" - testy podają stałą chwilę, więc wynik nie zależy od dnia uruchomienia.
     * Package-private: z zewnątrz modułu zawsze używamy zegara aplikacji.
     */
    List<EventSearchResultDto> search(EventFilter filter, Instant now) {
        EventFilter effective = filter.hasNoTimeWindow() ? withTodayWindow(filter, now) : filter;

        List<Event> events = find(EventSpecifications.from(effective), effective.effectiveLimit());
        boolean fallback = false;
        if (events.isEmpty() && effective.to() != null) {
            events = findNearestDay(effective, now);
            fallback = !events.isEmpty();
        }

        boolean isFallback = fallback;
        return events.stream()
                .map(event -> new EventSearchResultDto(mapper.toDto(event), distanceKm(event, filter), isFallback))
                .toList();
    }

    public EventDto getById(String id) {
        return repository.findById(id)
                .map(mapper::toDto)
                .orElseThrow(() -> new EventNotFoundException(id));
    }

    /** Wydarzenia o podanych id, posortowane po początku (potem po id). Nieznane id są pomijane. */
    public List<EventDto> getByIds(java.util.Collection<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return repository.findAllById(ids).stream()
                .sorted(java.util.Comparator.comparing(Event::getStart).thenComparing(Event::getId))
                .map(mapper::toDto)
                .toList();
    }

    private EventFilter withTodayWindow(EventFilter filter, Instant now) {
        LocalDate today = now.atZone(zone).toLocalDate();
        return filter.withTimeWindow(startOf(today), startOf(today.plusDays(1)));
    }

    /**
     * Zastępstwo za pusty wynik. Szukamy od końca okna, ale nigdy od chwili w przeszłości:
     *  1. pierwsze wydarzenie spełniające pozostałe filtry, które zaczyna się od max(to, teraz);
     *  2. jego dzień (lokalnie) -> wszystkie pasujące wydarzenia trwające tego dnia, które jeszcze się nie skończyły.
     * W kroku 2 łapią się też wydarzenia wielodniowe (np. wystawa) trwające w tym dniu.
     */
    private List<Event> findNearestDay(EventFilter filter, Instant now) {
        Instant searchFrom = max(filter.to().toInstant(), now);
        EventFilter withoutWindow = filter.withTimeWindow(null, null);

        Optional<Event> first = repository.findBy(
                EventSpecifications.from(withoutWindow).and(EventSpecifications.startsAtOrAfter(searchFrom)),
                query -> query.sortBy(DEFAULT_SORT).first());
        if (first.isEmpty()) {
            return List.of();
        }

        LocalDate day = first.get().getStart().atZone(zone).toLocalDate();
        EventFilter dayWindow = filter.withTimeWindow(startOf(day), startOf(day.plusDays(1)));
        return find(EventSpecifications.from(dayWindow).and(EventSpecifications.endsAfter(now)),
                filter.effectiveLimit());
    }

    /**
     * Fluent query Spring Data (findBy) daje sortowanie + LIMIT w SQL bez dodatkowego zapytania COUNT,
     * które robiłby findAll(spec, Pageable). Zwracamy zwykłą tablicę, bez metadanych stronicowania.
     */
    private List<Event> find(Specification<Event> spec, int limit) {
        return repository.findBy(spec, query -> query.sortBy(DEFAULT_SORT).limit(limit).all());
    }

    /** null, gdy klient nie podał punktu albo wydarzenie nie ma współrzędnych - nie zgadujemy odległości. */
    private static Double distanceKm(Event event, EventFilter filter) {
        Venue venue = event.getVenue();
        if (!filter.hasOrigin() || venue.lat() == null || venue.lng() == null) {
            return null;
        }
        return GeoDistance.km(filter.lat(), filter.lng(), venue.lat(), venue.lng());
    }

    private OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(zone).toOffsetDateTime();
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
