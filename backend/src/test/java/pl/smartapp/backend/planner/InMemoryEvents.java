package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * EventQueryService w pamięci dla testów bez bazy: ta sama semantyka okna co EventSpecifications
 * ("trwa w [from, to)"; bez końca = zaczyna się od from). Planner używa tylko okna i limitu.
 * Wczytuje też pliki z danymi (mock z data/ i zamrożona migawka plików scraperów) - testy na prawdziwych danych demo.
 */
public final class InMemoryEvents {

    /**
     * Zamrożona migawka plików scraperów (data/events_*.json z 1-8.12.2026), na której napisano testy
     * z konkretnymi liczbami / tytułami. Żywe data/ jest regularnie odświeżane, więc testy go nie czytają
     * (poza lekkim LiveDataSmokeTest). Ścieżka względem backend/ - Maven uruchamia testy w tym katalogu.
     */
    public static final String FIXTURE_DATA = "src/test/resources/fixtures/data-2026-12-01/";

    /** Ta sama migawka jako zasób Springa (np. dla app.seed.locations / SEED_LOCATIONS). */
    public static final String FIXTURE_DATA_CLASSPATH = "classpath:fixtures/data-2026-12-01/";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private InMemoryEvents() {
    }

    public static EventQueryService of(List<EventDto> data) {
        EventQueryService events = mock(EventQueryService.class);
        when(events.search(any())).thenAnswer(inv -> search(data, inv.getArgument(0)));
        return events;
    }

    private static List<EventSearchResultDto> search(List<EventDto> data, EventFilter f) {
        return data.stream()
                .filter(e -> f.from() == null || (e.end() != null ? e.end().isAfter(f.from()) : !e.start().isBefore(f.from())))
                .filter(e -> f.to() == null || e.start().isBefore(f.to()))
                .sorted(Comparator.comparing((EventDto e) -> e.start().toInstant()).thenComparing(EventDto::id))
                .limit(f.effectiveLimit())
                .map(e -> new EventSearchResultDto(e, null, false))
                .toList();
    }

    /** Plik z danymi: tablica wydarzeń (mock) albo { events: [...] } (scrapery). Ścieżka względem backend/. */
    public static List<EventDto> load(String... paths) {
        List<EventDto> result = new ArrayList<>();
        for (String path : paths) {
            JsonNode root = JSON.readTree(new File(path));
            JsonNode events = root.isArray() ? root : root.get("events");
            for (JsonNode node : events) {
                result.add(JSON.treeToValue(node, EventDto.class));
            }
        }
        return result;
    }
}
