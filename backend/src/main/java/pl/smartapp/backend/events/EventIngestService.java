package pl.smartapp.backend.events;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.events.dto.EventDto;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Wspólna ścieżka zapisu wydarzeń: dane startowe z plików (teraz) i POST /api/admin/events/import (etap 2).
 *
 * Kluczowa decyzja: przyjmujemy SUROWE węzły JSON i każde wydarzenie parsujemy osobno.
 * Gdybyśmy od razu deserializowali List<EventDto>, jedna zła data w jednym wydarzeniu
 * wywaliłaby całą paczkę. Tak - błędne wydarzenie trafia na listę odrzuconych, a reszta się zapisuje.
 */
@Service
public class EventIngestService {

    /** Prefiks źródła z małych liter/cyfr, myślnik, id w źródle - np. "gak-1234". */
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9]+-.+");

    private final EventRepository repository;
    private final EventMapper mapper;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    EventIngestService(EventRepository repository, EventMapper mapper, JsonMapper jsonMapper, Validator validator) {
        this.repository = repository;
        this.mapper = mapper;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
    }

    public record Rejected(int index, String id, List<String> errors) {
    }

    public record IngestResult(int received, List<String> savedIds, List<Rejected> rejected) {
    }

    /**
     * Zapisuje poprawne wydarzenia (insert albo update po id) w jednej transakcji.
     * Ponowne wczytanie tego samego wydarzenia nadpisuje rekord, nie tworzy duplikatu.
     */
    @Transactional
    public IngestResult ingest(List<JsonNode> nodes) {
        List<Event> valid = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < nodes.size(); i++) {
            JsonNode node = nodes.get(i);
            String id = idOf(node);

            EventDto dto;
            try {
                dto = jsonMapper.treeToValue(node, EventDto.class);
            } catch (JacksonException e) { // w Jackson 3 wyjątki są niesprawdzane (RuntimeException)
                rejected.add(new Rejected(i, id, List.of("Niepoprawny format: " + e.getOriginalMessage())));
                continue;
            }

            List<String> errors = validate(dto);
            if (errors.isEmpty() && !seenIds.add(dto.id())) {
                errors = List.of("Zduplikowane id w tej samej paczce");
            }
            if (!errors.isEmpty()) {
                rejected.add(new Rejected(i, id, errors));
                continue;
            }
            valid.add(mapper.toEntity(dto));
        }

        // Id jest przypisane z góry, więc Spring Data robi merge: SELECT, potem INSERT albo UPDATE.
        // Przy setkach wydarzeń to wystarczy; przy dużych paczkach można przejść na INSERT ... ON CONFLICT.
        repository.saveAll(valid);

        List<String> savedIds = valid.stream().map(Event::getId).toList();
        return new IngestResult(nodes.size(), savedIds, rejected);
    }

    private List<String> validate(EventDto dto) {
        List<String> errors = new ArrayList<>();
        for (ConstraintViolation<EventDto> violation : validator.validate(dto)) {
            errors.add(violation.getPropertyPath() + ": " + violation.getMessage());
        }
        if (dto.id() != null && !ID_PATTERN.matcher(dto.id()).matches()) {
            errors.add("id: musi mieć postać <źródło>-<id>, np. gak-1234");
        }
        if (dto.category() != null && EventCategory.find(dto.category()).isEmpty()) {
            errors.add("category: nieznana kategoria '" + dto.category() + "'");
        }
        if (dto.start() != null && dto.end() != null && dto.end().isBefore(dto.start())) {
            errors.add("end: nie może być wcześniej niż start");
        }
        if (dto.price() != null && dto.price().min() != null && dto.price().max() != null
                && dto.price().min().compareTo(dto.price().max()) > 0) {
            errors.add("price: min nie może być większe niż max");
        }
        return errors;
    }

    private static String idOf(JsonNode node) {
        JsonNode id = node.path("id");
        return id.isString() ? id.asString() : null;
    }
}
