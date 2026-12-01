package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pl.smartapp.backend.TestcontainersConfiguration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test całej ścieżki: HTTP -> kontroler -> serwis -> Specifications -> PostgreSQL (Testcontainers).
 * Profil dev (domyślny) wczytuje przy starcie ../data/mock_events.json (18 wydarzeń).
 * Scenariusze pochodzą z sekcji "Scenariusze pokryte przez mock" w EVENT_SCHEMA.md.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EventApiIntegrationTest {

    // Środek Wrzeszcza - punkt startowy w scenariuszu "Kuba".
    private static final String WRZESZCZ_LAT = "54.379";
    private static final String WRZESZCZ_LNG = "18.610";

    @Autowired
    MockMvc mvc;

    @Test
    void returnsAllMockEventsSortedByStart() throws Exception {
        mvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(18)))
                .andExpect(jsonPath("$[0].id").value("mock-010")); // najwcześniejszy start: 10:00
    }

    @Test
    void keepsNullsAndContractFormatInJson() throws Exception {
        // mock-008: źródło nie podaje ceny ani dostępności -> w JSON-ie mają być klucze z null, nie false/0.
        mvc.perform(get("/api/events/mock-008"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "\"price\":{\"min\":null,\"max\":null,\"currency\":\"PLN\",\"isFree\":null,\"raw\":null}")))
                .andExpect(content().string(containsString("\"accessibility\":{\"wheelchair\":null")))
                .andExpect(jsonPath("$.start").value("2026-12-01T18:00:00+01:00"))
                .andExpect(jsonPath("$.category").value("film"))
                .andExpect(jsonPath("$.venue.district").value("Przymorze"))
                .andExpect(jsonPath("$.source.name").exists());
    }

    @Test
    void planBForNowakFamily_indoorOnSaturday() throws Exception {
        mvc.perform(get("/api/events")
                        .param("from", "2026-12-05T00:00:00+01:00")
                        .param("to", "2026-12-06T00:00:00+01:00")
                        .param("indoor", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mock-014", "mock-015")));
    }

    @Test
    void kuba_freeEveningEventsNearWrzeszcz() throws Exception {
        mvc.perform(get("/api/events")
                        .param("from", "2026-12-01T18:00:00+01:00")
                        .param("to", "2026-12-02T00:00:00+01:00")
                        .param("free", "true")
                        .param("lat", WRZESZCZ_LAT).param("lng", WRZESZCZ_LNG).param("radiusKm", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mock-006", "mock-007")));
    }

    @Test
    void radiusExcludesEventsJustOutside() throws Exception {
        // mock-007 ~0.3 km, mock-006 ~1.0 km, mock-001 (Zaspa) ~1.9 km od punktu.
        mvc.perform(get("/api/events")
                        .param("lat", WRZESZCZ_LAT).param("lng", WRZESZCZ_LNG).param("radiusKm", "1.5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mock-006", "mock-007")));
    }

    @Test
    void olena_ukrainianLanguage() throws Exception {
        mvc.perform(get("/api/events").param("lang", "uk"))
                .andExpect(jsonPath("$[*].id", contains("mock-011", "mock-013")));
    }

    @Test
    void timeWindowIncludesEventsAlreadyInProgress() throws Exception {
        // Wystawa mock-010 trwa 10:00-18:00, więc o 12:00 nadal się odbywa.
        mvc.perform(get("/api/events")
                        .param("from", "2026-12-01T12:00:00+01:00")
                        .param("to", "2026-12-01T12:15:00+01:00"))
                .andExpect(jsonPath("$[*].id", contains("mock-010")));
    }

    @Test
    void maxPriceSkipsUnknownPrice() throws Exception {
        // Odpadają: mock-017 (od 60 zł) i mock-008 (cena nieznana - NIE traktujemy jej jako 0).
        mvc.perform(get("/api/events").param("maxPrice", "50"))
                .andExpect(jsonPath("$", hasSize(16)))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-008"))))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-017"))));
    }

    @Test
    void freeFalseMeansConfirmedPaidOnly() throws Exception {
        mvc.perform(get("/api/events").param("free", "false"))
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-008"))));
    }

    @Test
    void filtersByAudienceAndCategory() throws Exception {
        mvc.perform(get("/api/events").param("audience", "family"))
                .andExpect(jsonPath("$", hasSize(8)));
        mvc.perform(get("/api/events").param("category", "teatr,film"))
                .andExpect(jsonPath("$[*].id", contains("mock-008", "mock-017", "mock-014")));
    }

    @Test
    void rejectsInvalidParameters() throws Exception {
        mvc.perform(get("/api/events").param("category", "opera"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("category")));
        mvc.perform(get("/api/events").param("lat", "54.38"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("radiusKm")));
        mvc.perform(get("/api/events").param("maxPrice", "-5"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returns404ForUnknownEvent() throws Exception {
        mvc.perform(get("/api/events/nie-ma-takiego"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value(containsString("nie-ma-takiego")));
    }

    @Test
    void adminEndpointsAreBlockedForNow() throws Exception {
        mvc.perform(post("/api/admin/events/import"))
                .andExpect(status().isForbidden());
    }
}
