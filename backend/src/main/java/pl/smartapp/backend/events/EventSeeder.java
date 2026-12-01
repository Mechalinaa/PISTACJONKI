package pl.smartapp.backend.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import pl.smartapp.backend.events.EventImportService.ImportResult;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Wczytuje wydarzenia z plików JSON przy starcie aplikacji - tylko gdy tabela events jest pusta.
 *
 * Co wczytać, decyduje profil Springa (app.seed.locations = ${SEED_LOCATIONS:domyślne dla profilu}):
 *  - dev:  file:../data/mock_events.json - dane testowe (mock-*),
 *  - demo: file:../data/events_*.json    - prawdziwe dane ze scraperów (dane awaryjne do demo);
 *          mock-* jest tam zawsze odrzucany (EventIngestService), nawet gdyby ktoś wskazał mock_events.json.
 *
 * Dwa formaty plików:
 *  - goła tablica wydarzeń (mock_events.json) -> EventIngestService.ingest, jak dotąd;
 *  - paczka { source, fetchedAt, range, events } (pliki scraperów, ten sam kształt co body importu)
 *    -> EventImportService, ta sama ścieżka co POST /api/admin/events/import (łącznie ze sprawdzaniem
 *    prefiksu id), tylko bez usuwania nieaktualnych - tabela i tak jest pusta.
 *
 * Pusta baza = jedyny warunek, więc seed nigdy nie nadpisuje istniejących danych ani nie tworzy duplikatów.
 * Zepsuty plik jest pomijany z błędem w logu - pozostałe pliki i tak się wczytają.
 */
@Slf4j
@Component
class EventSeeder implements ApplicationRunner {

    private final EventRepository repository;
    private final EventIngestService ingestService;
    private final EventImportService importService;
    private final ResourcePatternResolver resourceResolver;
    private final JsonMapper jsonMapper;
    private final boolean enabled;
    private final List<String> locations;

    EventSeeder(EventRepository repository,
                EventIngestService ingestService,
                EventImportService importService,
                ResourcePatternResolver resourceResolver,
                JsonMapper jsonMapper,
                @Value("${app.seed.enabled:false}") boolean enabled,
                @Value("${app.seed.locations:}") List<String> locations) {
        this.repository = repository;
        this.ingestService = ingestService;
        this.importService = importService;
        this.resourceResolver = resourceResolver;
        this.jsonMapper = jsonMapper;
        this.enabled = enabled;
        this.locations = locations;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            return;
        }
        long existing = repository.count();
        if (existing > 0) {
            log.info("Seed pominięty: w bazie jest już {} wydarzeń", existing);
            return;
        }
        for (Resource resource : resolve()) {
            seedFrom(resource);
        }
    }

    private List<Resource> resolve() throws IOException {
        List<Resource> resources = new ArrayList<>();
        for (String location : locations) {
            if (location.isBlank()) {
                continue;
            }
            for (Resource resource : resourceResolver.getResources(location.strip())) {
                if (resource.exists()) {
                    resources.add(resource);
                } else {
                    log.warn("Seed: plik nie istnieje: {}", location);
                }
            }
        }
        if (resources.isEmpty()) {
            log.warn("Seed: nie znaleziono żadnych plików w {}", locations);
        }
        return resources;
    }

    private void seedFrom(Resource resource) throws IOException {
        JsonNode root;
        try (InputStream in = resource.getInputStream()) {
            root = jsonMapper.readTree(in);
        } catch (JacksonException e) {
            log.error("Seed: {} nie jest poprawnym JSON-em - pomijam ({})", resource.getFilename(),
                    e.getOriginalMessage());
            return;
        }

        if (root.isArray()) {
            seedArray(resource, root);
        } else if (root.isObject()) {
            seedBatch(resource, root);
        } else {
            log.error("Seed: {} nie zawiera ani tablicy wydarzeń, ani paczki (source, fetchedAt, range, events) - pomijam",
                    resource.getFilename());
        }
    }

    /** Goła tablica (mock_events.json): bez źródła i zakresu, więc bez sprawdzania prefiksu. */
    private void seedArray(Resource resource, JsonNode root) {
        List<JsonNode> nodes = new ArrayList<>();
        root.forEach(nodes::add);

        EventIngestService.IngestResult result = ingestService.ingest(nodes);
        log.info("Seed z {}: zapisano {}/{} wydarzeń", resource.getFilename(),
                result.savedIds().size(), result.received());
        result.rejected().forEach(r -> log.warn("Seed: odrzucono wydarzenie #{} (id={}): {}",
                r.index(), r.id(), r.errors()));
    }

    /** Plik scrapera { source, fetchedAt, range, events }: ta sama ścieżka co import. */
    private void seedBatch(Resource resource, JsonNode root) {
        ImportBatch batch;
        try {
            batch = ImportBatch.parse(root);
        } catch (ImportBatch.InvalidBatchException e) {
            log.error("Seed: {} ma niepoprawny kształt paczki - pomijam: {}", resource.getFilename(), e.errors());
            return;
        }
        ImportResult result;
        try {
            result = importService.importBatch(batch, EventImportService.Mode.SEED);
        } catch (ErrorResponseException e) {
            log.error("Seed: import {} nie powiódł się: {}", resource.getFilename(), e.getBody().getDetail());
            return;
        }
        log.info("Seed z {} (źródło {}): zapisano {}/{} wydarzeń", resource.getFilename(), result.source(),
                result.inserted() + result.updated(), batch.events().size());
        result.rejected().forEach(r -> log.warn("Seed: odrzucono wydarzenie #{} (id={}): {}",
                r.index(), r.id(), r.errors()));
    }
}
