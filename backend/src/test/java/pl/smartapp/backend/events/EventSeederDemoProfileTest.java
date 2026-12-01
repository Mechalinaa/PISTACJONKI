package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pl.smartapp.backend.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profil demo: seed z plików scraperów (format paczki { source, fetchedAt, range, events }) i blokada danych
 * testowych. SEED_LOCATIONS celowo wskazuje TAKŻE mock_events.json - na demo nie może się wczytać.
 *
 * Osobny kontekst = osobna, pusta baza, więc seed naprawdę się wykonuje.
 */
@SpringBootTest(properties = "SEED_LOCATIONS=classpath:import/events_gak.json,file:../data/events_wbp.json,file:../data/mock_events.json")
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
        // Trzecie źródło (biblioteka WBP) - prawdziwy plik scrapera, bez whitelisty źródeł w backendzie.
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
    void defaultDemoLocationFindsScraperFilesFromBackendDirectory() throws Exception {
        // Domyślna wartość z application-demo.properties; Maven uruchamia testy w katalogu backend/.
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("file:../data/events_*.json");
        assertThat(files).extracting(Resource::getFilename).contains("events_gak.json", "events_wbp.json")
                .doesNotContain("mock_events.json", "venues.json");
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
