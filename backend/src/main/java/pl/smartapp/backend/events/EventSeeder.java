package pl.smartapp.backend.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Wczytuje wydarzenia z plików JSON przy starcie aplikacji - tylko gdy tabela events jest pusta.
 *
 * Co wczytać, decyduje profil Springa (application-{profil}.properties):
 *  - dev:  file:../data/mock_events.json   (dane testowe),
 *  - demo: file:../data/events_*.json      (dane awaryjne do demo - etap 2).
 * Pusta baza = jedyny warunek, więc seed nigdy nie nadpisuje istniejących danych ani nie tworzy duplikatów.
 * Zapis idzie przez EventIngestService - te same reguły walidacji co import.
 */
@Slf4j
@Component
class EventSeeder implements ApplicationRunner {

    private final EventRepository repository;
    private final EventIngestService ingestService;
    private final ResourcePatternResolver resourceResolver;
    private final JsonMapper jsonMapper;
    private final boolean enabled;
    private final List<String> locations;

    EventSeeder(EventRepository repository,
                EventIngestService ingestService,
                ResourcePatternResolver resourceResolver,
                JsonMapper jsonMapper,
                @Value("${app.seed.enabled:false}") boolean enabled,
                @Value("${app.seed.locations:}") List<String> locations) {
        this.repository = repository;
        this.ingestService = ingestService;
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
            for (Resource resource : resourceResolver.getResources(location)) {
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
        }
        if (!root.isArray()) {
            log.error("Seed: {} nie zawiera tablicy wydarzeń - pomijam", resource.getFilename());
            return;
        }
        List<JsonNode> nodes = new ArrayList<>();
        root.forEach(nodes::add);

        EventIngestService.IngestResult result = ingestService.ingest(nodes);
        log.info("Seed z {}: zapisano {}/{} wydarzeń", resource.getFilename(),
                result.savedIds().size(), result.received());
        result.rejected().forEach(r -> log.warn("Seed: odrzucono wydarzenie #{} (id={}): {}",
                r.index(), r.id(), r.errors()));
    }
}
