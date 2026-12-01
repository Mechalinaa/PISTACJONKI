package pl.smartapp.backend.events;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;

import java.util.List;

/**
 * Publiczne API modułu events do odczytu.
 * Z tego serwisu (a nie z repozytorium) korzystają kontroler i w przyszłości inne moduły
 * (plans, recommendations), więc dostają gotowe DTO zgodne z EVENT_SCHEMA.md.
 */
@Service
@Transactional(readOnly = true)
public class EventQueryService {

    private static final Sort DEFAULT_SORT = Sort.by("start", "id");

    private final EventRepository repository;
    private final EventMapper mapper;

    EventQueryService(EventRepository repository, EventMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    public List<EventDto> search(EventFilter filter) {
        return repository.findAll(EventSpecifications.from(filter), DEFAULT_SORT).stream()
                .map(mapper::toDto)
                .toList();
    }

    public EventDto getById(String id) {
        return repository.findById(id)
                .map(mapper::toDto)
                .orElseThrow(() -> new EventNotFoundException(id));
    }
}
