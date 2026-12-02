package pl.smartapp.backend.events;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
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
 * Wspólna ścieżka walidacji i zapisu wydarzeń: dane startowe z plików (EventSeeder)
 * i POST /api/admin/events/import (EventImportService buduje na validate()).
 *
 * Kluczowa decyzja: przyjmujemy SUROWE węzły JSON i każde wydarzenie parsujemy osobno.
 * Gdybyśmy od razu deserializowali List<EventDto>, jedna zła data w jednym wydarzeniu
 * wywaliłaby całą paczkę. Tak - błędne wydarzenie trafia na listę odrzuconych, a reszta się zapisuje.
 *
 * Zabezpieczenie demo: na profilu "demo" wydarzenia z id mock-* (dane testowe) są zawsze odrzucane -
 * niezależnie od tego, czy przyszły z pliku, czy z importu. Jury sprawdza linki, a za wymyślone dane jest 0 pkt.
 */
@Slf4j
@Service
public class EventIngestService {

    /** Prefiks id danych testowych z data/mock_events.json. */
    static final String MOCK_PREFIX = "mock-";

    /** Prefiks źródła z małych liter/cyfr, myślnik, id w źródle - np. "gak-1234". */
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9]+-.+");

    private final EventRepository repository;
    private final EventMapper mapper;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final EventDuplicateService duplicateService;
    private final boolean rejectMock;

    EventIngestService(EventRepository repository, EventMapper mapper, JsonMapper jsonMapper, Validator validator,
                       EventDuplicateService duplicateService, Environment environment) {
        this.repository = repository;
        this.mapper = mapper;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.duplicateService = duplicateService;
        // Sprawdzamy profil wprost (a nie osobną flagą w properties), żeby nie dało się tego wyłączyć przypadkiem.
        this.rejectMock = environment.matchesProfiles("demo");
    }

    public record Rejected(int index, String id, List<String> errors) {
    }

    public record IngestResult(int received, List<String> savedIds, List<Rejected> rejected) {
    }

    /** Wynik walidacji paczki: encje gotowe do zapisu i odrzucone wydarzenia. Nic jeszcze nie jest zapisane. */
    record Validated(List<Event> valid, List<Rejected> rejected) {
    }

    /**
     * Zapisuje poprawne wydarzenia (insert albo update po id) w jednej transakcji.
     * Ponowne wczytanie tego samego wydarzenia nadpisuje rekord, nie tworzy duplikatu.
     * Na koniec przelicza duplikaty między różnymi id (EventDuplicateService) - tak samo jak import.
     * Bez sprawdzania prefiksu źródła - to ścieżka dla gołej tablicy (np. mock_events.json na dev).
     */
    @Transactional
    public IngestResult ingest(List<JsonNode> nodes) {
        Validated validated = validate(nodes, null);

        // Id jest przypisane z góry, więc Spring Data robi merge: SELECT, potem INSERT albo UPDATE.
        // Przy setkach wydarzeń to wystarczy; przy dużych paczkach można przejść na INSERT ... ON CONFLICT.
        repository.saveAll(validated.valid());
        duplicateService.refresh();

        List<String> savedIds = validated.valid().stream().map(Event::getId).toList();
        return new IngestResult(nodes.size(), savedIds, validated.rejected());
    }

    /**
     * Parsuje i waliduje każde wydarzenie osobno, niczego nie zapisuje.
     *
     * @param requiredSource gdy nie null: id musi zaczynać się od "{requiredSource}-".
     *                       Dzięki temu paczka GAK nie zapisze ani nie nadpisze wydarzeń innego źródła.
     */
    Validated validate(List<JsonNode> nodes, String requiredSource) {
        List<Event> valid = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        int mockRejected = 0;

        for (int i = 0; i < nodes.size(); i++) {
            JsonNode node = nodes.get(i);
            String id = idOf(node);

            if (rejectMock && id != null && id.startsWith(MOCK_PREFIX)) {
                rejected.add(new Rejected(i, id, List.of("id: dane testowe (mock-*) są zablokowane na profilu demo")));
                mockRejected++;
                continue;
            }

            EventDto dto;
            try {
                dto = jsonMapper.treeToValue(node, EventDto.class);
            } catch (JacksonException e) { // w Jackson 3 wyjątki są niesprawdzane (RuntimeException)
                rejected.add(new Rejected(i, id, List.of("Niepoprawny format: " + e.getOriginalMessage())));
                continue;
            }

            List<String> errors = validate(dto);
            if (requiredSource != null && dto.id() != null && !dto.id().startsWith(requiredSource + "-")) {
                errors.add("id: musi zaczynać się od '" + requiredSource + "-' (źródło paczki)");
            }
            if (errors.isEmpty() && !seenIds.add(dto.id())) {
                errors = List.of("Zduplikowane id w tej samej paczce");
            }
            if (!errors.isEmpty()) {
                rejected.add(new Rejected(i, id, errors));
                continue;
            }
            valid.add(mapper.toEntity(dto));
        }

        if (mockRejected > 0) {
            log.warn("Profil demo: odrzucono {} wydarzeń testowych (mock-*) - dane testowe nie mogą trafić do demo",
                    mockRejected);
        }
        return new Validated(valid, rejected);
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
        EventDto.OpeningHoursDto opening = dto.openingHours();
        // Format HH:mm sprawdzają adnotacje; tu tylko kolejność ("HH:mm" porównuje się poprawnie jako tekst, "24:00" na końcu).
        if (opening != null && opening.from() != null && opening.to() != null && opening.from().compareTo(opening.to()) >= 0) {
            errors.add("openingHours: from musi być wcześniej niż to");
        }
        return errors;
    }

    private static String idOf(JsonNode node) {
        JsonNode id = node.path("id");
        return id.isString() ? id.asString() : null;
    }
}
