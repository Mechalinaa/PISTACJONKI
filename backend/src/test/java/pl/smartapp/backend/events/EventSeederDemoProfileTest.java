package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pl.smartapp.backend.TestcontainersConfiguration;
import pl.smartapp.backend.planner.InMemoryEvents;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profil demo: seed z plików scraperów (format paczki { source, fetchedAt, range, events }) i blokada danych
 * testowych. SEED_LOCATIONS celowo wskazuje TAKŻE mock_events.json - na demo nie może się wczytać.
 * Plik WBP pochodzi z zamrożonej migawki (InMemoryEvents.FIXTURE_DATA_CLASSPATH), nie z żywego data/.
 *
 * Osobny kontekst = osobna, pusta baza, więc seed naprawdę się wykonuje.
 */
@SpringBootTest(properties = "SEED_LOCATIONS=classpath:import/events_gak.json,"
        + InMemoryEvents.FIXTURE_DATA_CLASSPATH + "events_wbp.json,file:../data/mock_events.json")
@ActiveProfiles("demo")
@Import(TestcontainersConfiguration.class)
class EventSeederDemoProfileTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EventIngestService ingestService;
    @Autowired
    JsonMapper jsonMapper;

    @Test
    void seedsScraperFileInBatchFormatAndNeverMock() {
        assertThat(count("select count(*) from events where source_key = 'gak'")).isEqualTo(28);
        assertThat(count("select count(*) from events where id like 'mock-%'")).isZero();
        assertThat(count("select count(*) from event_imports where source_key = 'gak' and origin = 'SEED'"))
                .isEqualTo(1);
    }

    @Test
    void seedsRealWbpFileAsNewSource() {
        // Trzecie źródło (biblioteka WBP) - prawdziwy plik scrapera (migawka), bez whitelisty źródeł w backendzie.
        assertThat(count("select count(*) from events where source_key = 'wbp'")).isEqualTo(52);
        assertThat(count("select count(*) from event_imports where source_key = 'wbp' and origin = 'SEED'"))
                .isEqualTo(1);
    }

    @Test
    void mockEventsAreRejectedOnDemoEvenWhenIngestedDirectly() throws Exception {
        JsonNode mock = jsonMapper.readTree(new File("../data/mock_events.json"));
        List<JsonNode> nodes = new ArrayList<>();
        mock.forEach(nodes::add);

        EventIngestService.IngestResult result = ingestService.ingest(nodes);

        assertThat(result.savedIds()).isEmpty();
        assertThat(result.rejected()).hasSize(18)
                .allSatisfy(r -> assertThat(r.errors()).containsExactly(
                        "id: dane testowe (mock-*) są zablokowane na profilu demo"));
    }

    @Test
    void defaultDemoLocationPatternMatchesOnlyScraperFiles(@TempDir Path dataDir) throws Exception {
        // Ten sam wzorzec co domyślne app.seed.locations w application-demo.properties (file:../data/events_*.json),
        // ale na katalogu tymczasowym o układzie data/ - żeby nie zależeć od aktualnej zawartości data/.
        for (String name : List.of("events_gak.json", "events_wbp.json", "mock_events.json", "venues.json")) {
            Files.writeString(dataDir.resolve(name), "{}");
        }
        String pattern = "file:" + dataDir.toAbsolutePath() + "/events_*.json";

        Resource[] files = new PathMatchingResourcePatternResolver().getResources(pattern);

        assertThat(files).extracting(Resource::getFilename)
                .containsExactlyInAnyOrder("events_gak.json", "events_wbp.json");
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
