package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.TestcontainersConfiguration;
import pl.smartapp.backend.events.EventIngestService.IngestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Zapis wydarzeń: błędne rekordy odrzucamy pojedynczo, poprawne zapisujemy, ponowny zapis nie dubluje.
 * @Transactional na teście = po każdym teście rollback, więc dane z mocka zostają nietknięte dla innych testów.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class EventIngestServiceTest {

    private static final String VALID = """
            {
              "id": "test-1", "title": "Wieczór planszówek", "description": null, "category": "spotkanie",
              "tags": [], "start": "2026-12-10T18:00:00+01:00", "end": null,
              "venue": {"name": "Klub", "address": null, "district": null, "lat": null, "lng": null},
              "price": {"min": null, "max": null, "currency": "PLN", "isFree": null, "raw": null},
              "indoor": null,
              "audience": {"ageMin": null, "familyFriendly": null, "seniorFriendly": null},
              "languages": ["pl"],
              "accessibility": {"wheelchair": null, "elevator": null, "accessibleToilet": null,
                                "inductionLoop": null, "stepFree": null},
              "registrationRequired": null,
              "source": {"name": "Test", "url": "https://example.com"},
              "url": "https://example.com/event/1",
              "fetchedAt": "2026-12-01T08:00:00+01:00"
            }
            """;

    @Autowired
    EventIngestService ingestService;
    @Autowired
    EventQueryService queryService;
    @Autowired
    EventRepository repository;
    @Autowired
    JsonMapper jsonMapper;

    @Test
    void invalidEventsAreRejectedWithoutStoppingTheRest() {
        List<JsonNode> nodes = List.of(
                json(VALID),
                modified(VALID, "id", "test-2", "start", "jutro wieczorem"), // zły format daty
                modified(VALID, "id", "test-3", "category", "opera"),         // nieznana kategoria
                modified(VALID, "id", "test-4", "title", ""),                 // brak tytułu
                json(VALID));                                                 // duplikat id w paczce

        IngestResult result = ingestService.ingest(nodes);

        assertThat(result.received()).isEqualTo(5);
        assertThat(result.savedIds()).containsExactly("test-1");
        assertThat(result.rejected()).extracting(EventIngestService.Rejected::index).containsExactly(1, 2, 3, 4);
        assertThat(result.rejected()).extracting(EventIngestService.Rejected::id)
                .containsExactly("test-2", "test-3", "test-4", "test-1");
        assertThat(result.rejected().get(1).errors()).anySatisfy(e -> assertThat(e).contains("category"));
    }

    @Test
    void reIngestUpdatesInsteadOfDuplicating() {
        long before = repository.count();

        ingestService.ingest(List.of(json(VALID)));
        ingestService.ingest(List.of(modified(VALID, "title", "Nowy tytuł")));

        assertThat(repository.count()).isEqualTo(before + 1);
        assertThat(queryService.getById("test-1").title()).isEqualTo("Nowy tytuł");
    }

    @Test
    void storedNullsComeBackAsNulls() {
        ingestService.ingest(List.of(json(VALID)));
        repository.flush();

        var event = queryService.getById("test-1");
        assertThat(event.indoor()).isNull();
        assertThat(event.price().isFree()).isNull();
        assertThat(event.audience().familyFriendly()).isNull();
        assertThat(event.accessibility().wheelchair()).isNull();
    }

    @Test
    void endBeforeStartIsRejected() {
        IngestResult result = ingestService.ingest(List.of(modified(VALID, "end", "2026-12-10T17:00:00+01:00")));
        assertThat(result.savedIds()).isEmpty();
        assertThat(result.rejected().getFirst().errors()).anySatisfy(e -> assertThat(e).contains("end"));
    }

    private JsonNode json(String text) {
        return jsonMapper.readTree(text);
    }

    /** Kopia VALID z podmienionymi polami najwyższego poziomu (pary klucz, wartość). */
    private JsonNode modified(String base, String... keyValues) {
        var node = (tools.jackson.databind.node.ObjectNode) json(base);
        List<String> pairs = new ArrayList<>(List.of(keyValues));
        for (int i = 0; i < pairs.size(); i += 2) {
            node.put(pairs.get(i), pairs.get(i + 1));
        }
        return node;
    }
}
