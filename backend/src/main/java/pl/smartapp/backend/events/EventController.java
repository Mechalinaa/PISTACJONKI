package pl.smartapp.backend.events;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.events.dto.EventSourceDto;

import java.util.List;

/**
 * Publiczne API wydarzeń - używane przez frontend (Ania), agenta AI (Neon) i planner (Wiktor).
 * Kontroler jest cienki: tłumaczy HTTP na wywołanie serwisu, żadnej logiki biznesowej.
 */
@RestController
@RequestMapping("/api/events")
class EventController {

    private final EventQueryService queryService;
    private final EventSourcesService sourcesService;
    private final EventLocalizer localizer;

    EventController(EventQueryService queryService, EventSourcesService sourcesService, EventLocalizer localizer) {
        this.queryService = queryService;
        this.sourcesService = sourcesService;
        this.localizer = localizer;
    }

    /**
     * GET /api/events?from=...&to=...&category=muzyka,teatr&maxPrice=50&includeUnknownPrice=false&free=true
     *                &lat=54.38&lng=18.60&radiusKm=3&indoor=true&audience=seniorzy,rodziny&lang=pl,en
     *                &tags=plener,gry&timeKnown=true&limit=50
     * Zwraca tablicę wydarzeń (format EVENT_SCHEMA.md + distanceKm + fallback) posortowaną po start,
     * najwyżej limit (domyślnie 100). Brak from/to = dziś; pusty wynik = najbliższy dzień z fallback = true.
     * Brak parametru = brak filtra. Nieprawidłowy parametr = 400 (ProblemDetail).
     * Kontrakt dla frontendu i agenta: docs/EVENTS_API.md. Opis parametrów w kodzie: EventFilter.
     */
    @GetMapping
    List<EventSearchResultDto> search(@Valid EventFilter filter) {
        // Accept-Language: en -> opisy po angielsku (z cache; brakujące tłumaczymy w tle). Filtry działają na oryginale.
        return localizer.localizeResults(queryService.search(filter));
    }

    /**
     * GET /api/events/sources - [{source, name, count, upcomingCount, lastFetchedAt, lastImportedAt}].
     * Stała ścieżka "/sources" ma pierwszeństwo przed wzorcem "/{id}", więc nie koliduje z getById.
     */
    @GetMapping("/sources")
    List<EventSourceDto> sources() {
        return sourcesService.list();
    }

    @GetMapping("/{id}")
    EventDto getById(@PathVariable String id) {
        return localizer.localize(queryService.getById(id));
    }
}
