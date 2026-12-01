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
 * Wczytuje też pliki z data/ (mock i pliki scraperów) - testy na prawdziwych danych demo.
 */
public final class InMemoryEvents {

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

    /** Plik z data/: tablica wydarzeń (mock) albo { events: [...] } (scrapery). Ścieżka względem backend/. */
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
