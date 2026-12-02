package pl.smartapp.backend.events;

import pl.smartapp.backend.events.dto.EventDto;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Testy plannera na plikach danych bez bazy: pomija duplikaty tak jak wyszukiwanie w bazie
 * (EventDeduplicator na encjach z EventMapper, ta sama kolejność źródeł co app.events.source-priority).
 * Bez tego testy "w pamięci" widzą wydarzenia, których API nigdy nie zwróci (np. GAK i jego przedruk w Trojmiasto.pl).
 */
public final class DedupedEvents {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final List<String> SOURCE_PRIORITY = List.of("gak", "wbp", "trojmiasto");

    private DedupedEvents() {
    }

    /** Wydarzenia główne i unikalne (bez oznaczonych jako duplikat). */
    public static List<EventDto> withoutDuplicates(List<EventDto> events) {
        Map<String, String> duplicates = duplicates(events);
        return events.stream().filter(e -> !duplicates.containsKey(e.id())).toList();
    }

    /** id duplikatu -> id wydarzenia głównego. */
    public static Map<String, String> duplicates(List<EventDto> events) {
        EventMapper mapper = new EventMapper(WARSAW);
        List<Event> entities = events.stream().map(mapper::toEntity).toList();
        return new EventDeduplicator(WARSAW, SOURCE_PRIORITY).findDuplicates(entities);
    }
}
