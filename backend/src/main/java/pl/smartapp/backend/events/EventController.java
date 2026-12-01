package pl.smartapp.backend.events;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;

import java.util.List;

/**
 * Publiczne API wydarzeń - używane przez frontend (Ania), agenta AI (Neon) i planner (Wiktor).
 * Kontroler jest cienki: tłumaczy HTTP na wywołanie serwisu, żadnej logiki biznesowej.
 */
@RestController
@RequestMapping("/api/events")
class EventController {

    private final EventQueryService queryService;

    EventController(EventQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * GET /api/events?from=...&to=...&category=muzyka,teatr&maxPrice=50&free=true
     *                &lat=54.38&lng=18.60&radiusKm=3&indoor=true&audience=family&lang=pl,en
     * Zwraca tablicę wydarzeń (format EVENT_SCHEMA.md) posortowaną po start.
     * Brak parametru = brak filtra. Nieprawidłowy parametr = 400 (ProblemDetail).
     */
    @GetMapping
    List<EventDto> search(@Valid EventFilter filter) {
        return queryService.search(filter);
    }

    @GetMapping("/{id}")
    EventDto getById(@PathVariable String id) {
        return queryService.getById(id);
    }
}
