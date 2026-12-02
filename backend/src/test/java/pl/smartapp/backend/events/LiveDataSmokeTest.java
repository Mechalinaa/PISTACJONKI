package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import pl.smartapp.backend.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * Lekki test "dymny" na ŻYWYCH plikach scraperów (../data/events_*.json - to samo, co seed na profilu demo).
 *
 * Dane są regularnie odświeżane, więc celowo BEZ asercji na liczby, daty czy tytuły - tylko kontrakt:
 * każdy plik jest poprawną paczką (ImportBatch.parse, jak w EventSeeder), source zgadza się z nazwą pliku,
 * paczka nie jest pusta i każde wydarzenie przechodzi walidację importu (EventIngestService.validate,
 * łącznie z prefiksem id). Nic nie jest zapisywane do bazy.
 * Testy ze szczegółowymi oczekiwaniami korzystają z zamrożonej migawki (InMemoryEvents.FIXTURE_DATA).
 * Brak katalogu data/ (albo plików events_*.json) = test pominięty.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LiveDataSmokeTest {

    // Maven uruchamia testy w katalogu backend/ - tak samo liczy ścieżkę seed w application-demo.properties.
    private static final Path LIVE_DATA = Path.of("../data");

    @Autowired
    EventIngestService ingestService;
    @Autowired
    JsonMapper jsonMapper;

    @Test
    void everyLiveScraperFileIsAValidNonEmptyImportBatch() throws IOException {
        assumeThat(Files.isDirectory(LIVE_DATA)).as("brak katalogu %s", LIVE_DATA).isTrue();
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(LIVE_DATA, "events_*.json")) {
            stream.forEach(files::add);
        }
        assumeThat(files).as("brak plików events_*.json w %s", LIVE_DATA).isNotEmpty();

        for (Path file : files) {
            String fileName = file.getFileName().toString();
            String expectedSource = fileName.substring("events_".length(), fileName.length() - ".json".length());

            ImportBatch batch = ImportBatch.parse(jsonMapper.readTree(file.toFile()));

            assertThat(batch.source()).as("source w %s", fileName).isEqualTo(expectedSource);
            assertThat(batch.events()).as("wydarzenia w %s", fileName).isNotEmpty();

            List<JsonNode> events = batch.events();
            EventIngestService.Validated validated = ingestService.validate(events, batch.source());
            assertThat(validated.rejected()).as("odrzucone wydarzenia w %s", fileName).isEmpty();
            assertThat(validated.valid()).as("poprawne wydarzenia w %s", fileName).hasSameSizeAs(events);
        }
    }
}
