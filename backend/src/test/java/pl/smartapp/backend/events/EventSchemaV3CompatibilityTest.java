package pl.smartapp.backend.events;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.TestcontainersConfiguration;
import pl.smartapp.backend.events.EventIngestService.IngestResult;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;
import pl.smartapp.backend.planner.InMemoryEvents;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.smartapp.backend.events.EventApiIntegrationTest.allMockDates;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Zgodność z EVENT_SCHEMA.md v2/v3 na prawdziwych danych ze scrapera GAK (zamrożona migawka events_gak.json, InMemoryEvents.FIXTURE_DATA).
 *
 * Plik ma format paczki importu {source, range, events}, więc bierzemy z niego tablicę "events"
 * i zapisujemy ją tym samym serwisem, którego używa seeder.
 * @Transactional = rollback po każdym teście, więc dane z mocka zostają nietknięte dla innych testów.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class EventSchemaV3CompatibilityTest {

    // Zamrożona migawka (1-8.12.2026) - żywe data/events_gak.json jest regularnie odświeżane.
    private static final File GAK_FILE = new File(InMemoryEvents.FIXTURE_DATA + "events_gak.json");

    @Autowired
    EventIngestService ingestService;
    @Autowired
    EventQueryService queryService;
    @Autowired
    EntityManager entityManager;
    @Autowired
    JsonMapper jsonMapper;
    @Autowired
    MockMvc mvc;

    @Test
    void allGakEventsAreAccepted() {
        IngestResult result = ingestGak();

        assertThat(result.rejected()).isEmpty();
        assertThat(result.savedIds()).hasSize(28);
    }

    @Test
    void v3FieldsSurviveDatabaseRoundTrip() {
        ingestGak();
        // flush = wyślij INSERT-y do bazy, clear = zapomnij encje z pamięci.
        // Dzięki temu getById naprawdę czyta z PostgreSQL (jsonb, varchar[]), a nie z cache Hibernate.
        entityManager.flush();
        entityManager.clear();

        // Wydarzenie wielomiesięczne bez znanej godziny.
        EventDto workshop = queryService.getById("gak-30067");
        assertThat(workshop.timeKnown()).isFalse();
        assertThat(workshop.raw()).isEqualTo(new RawDto("04 marzec - 16 grudzień", "18:00-20:00"));
        assertThat(workshop.sourceCategory()).isEqualTo("warsztat");
        assertThat(workshop.organizer()).isEqualTo("GAK Projektornia");
        assertThat(workshop.imageUrl()).startsWith("https://gak.gda.pl/");
        assertThat(workshop.audience().groups()).containsExactly("dorosli", "mlodziez");
        assertThat(workshop.languages()).isEmpty(); // GAK nie podaje języka - nie wpisujemy "pl"
        assertThat(workshop.isOnline()).isNull();
        assertThat(workshop.accessibility().signLanguage()).isNull();

        // Nowa kategoria v2 + link do zapisów + seria.
        EventDto literature = queryService.getById("gak-33694-2026-12-07");
        assertThat(literature.category()).isEqualTo("literatura");
        assertThat(literature.seriesId()).isEqualTo("gak-33694");
        assertThat(literature.bookingUrl()).isEqualTo("https://forms.cloud.microsoft/e/dmjqpUW1rQ");
        assertThat(literature.timeKnown()).isTrue();

        assertThat(queryService.getById("gak-33169").isOnline()).isTrue();
    }

    @Test
    void jsonContainsNewFieldsWithNullsForV1Data() throws Exception {
        // mock-008 to dane v1: brak timeKnown -> true, brak groups -> [], reszta nowych pól -> null.
        mvc.perform(get("/api/events/mock-008"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeKnown").value(true))
                .andExpect(jsonPath("$.audience.groups").isEmpty())
                .andExpect(content().string(containsString("\"raw\":{\"dateText\":null,\"timeText\":null}")))
                .andExpect(content().string(containsString("\"isOnline\":null")))
                .andExpect(content().string(containsString("\"bookingUrl\":null")))
                .andExpect(content().string(containsString("\"signLanguage\":null")));
    }

    @Test
    void newCategoriesCanBeFiltered() throws Exception {
        ingestGak();
        entityManager.flush();

        mvc.perform(allMockDates().param("category", "literatura"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void filtersUseV3FieldsOnGakData() throws Exception {
        ingestGak();
        entityManager.flush();

        // timeKnown=false: tylko 6 wydarzeń GAK "sama data" (mock ma same znane godziny).
        mvc.perform(allMockDates().param("timeKnown", "false"))
                .andExpect(jsonPath("$.length()").value(6));
        // dzieci: tylko przez audience.groups (7 w GAK; mock nie ma groups).
        mvc.perform(allMockDates().param("audience", "dzieci"))
                .andExpect(jsonPath("$.length()").value(7));
        // seniorzy: 17 z mocka (flaga seniorFriendly) + 9 z GAK (groups) - bez dublowania.
        mvc.perform(allMockDates().param("audience", "seniorzy").param("limit", "500"))
                .andExpect(jsonPath("$.length()").value(26));
    }

    private IngestResult ingestGak() {
        JsonNode root = jsonMapper.readTree(GAK_FILE);
        List<JsonNode> events = new ArrayList<>();
        root.get("events").forEach(events::add);
        return ingestService.ingest(events);
    }
}
