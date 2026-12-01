package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pl.smartapp.backend.TestcontainersConfiguration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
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
        mvc.perform(allMockDates())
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
        mvc.perform(allMockDates()
                        .param("lat", WRZESZCZ_LAT).param("lng", WRZESZCZ_LNG).param("radiusKm", "1.5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mock-006", "mock-007")));
    }

    @Test
    void olena_ukrainianLanguage() throws Exception {
        mvc.perform(allMockDates().param("lang", "uk"))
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
    void maxPriceIncludesUnknownPriceByDefault() throws Exception {
        // Odpada tylko mock-017 (od 60 zł). mock-008 (cena nieznana) zostaje - i nadal ma price.min = null
        // (sprawdza to keepsNullsAndContractFormatInJson), więc UI pokaże "brak danych", a nie "0 zł".
        mvc.perform(allMockDates().param("maxPrice", "50"))
                .andExpect(jsonPath("$", hasSize(17)))
                .andExpect(jsonPath("$[*].id", hasItem("mock-008")))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-017"))));
    }

    @Test
    void maxPriceCanSkipUnknownPrice() throws Exception {
        // Odpadają: mock-017 (od 60 zł) i mock-008 (cena nieznana - NIE traktujemy jej jako 0).
        mvc.perform(allMockDates().param("maxPrice", "50").param("includeUnknownPrice", "false"))
                .andExpect(jsonPath("$", hasSize(16)))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-008"))))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-017"))));
    }

    @Test
    void maxPriceZeroMeansConfirmedFreeOrUnknown() throws Exception {
        // 10 wydarzeń ma isFree = true; mock-008 dochodzi tylko jako "cena nieznana".
        mvc.perform(allMockDates().param("maxPrice", "0").param("includeUnknownPrice", "false"))
                .andExpect(jsonPath("$", hasSize(10)));
        mvc.perform(allMockDates().param("maxPrice", "0"))
                .andExpect(jsonPath("$", hasSize(11)));
    }

    @Test
    void filtersByTagsIgnoringCase() throws Exception {
        mvc.perform(allMockDates().param("tags", "gry,ceramika"))
                .andExpect(jsonPath("$[*].id", containsInAnyOrder("mock-002", "mock-005")));
        mvc.perform(allMockDates().param("tags", " GRY "))
                .andExpect(jsonPath("$[*].id", contains("mock-005")));
    }

    @Test
    void filtersByTimeKnown() throws Exception {
        // Mock to dane v1 - wszystkie godziny są znane.
        mvc.perform(allMockDates().param("timeKnown", "true"))
                .andExpect(jsonPath("$", hasSize(18)));
        mvc.perform(allMockDates().param("timeKnown", "false"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void limitCapsResultsKeepingSortOrder() throws Exception {
        mvc.perform(allMockDates().param("limit", "3"))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value("mock-010"));
    }

    @Test
    void freeFalseMeansConfirmedPaidOnly() throws Exception {
        mvc.perform(allMockDates().param("free", "false"))
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-008"))));
    }

    @Test
    void filtersByAudienceAndCategory() throws Exception {
        // Mock nie ma audience.groups - "rodziny" i "seniorzy" działają przez flagi z v1.
        mvc.perform(allMockDates().param("audience", "rodziny"))
                .andExpect(jsonPath("$", hasSize(8)));
        mvc.perform(allMockDates().param("audience", "seniorzy"))
                .andExpect(jsonPath("$", hasSize(17)))
                .andExpect(jsonPath("$[*].id", not(hasItem("mock-007"))));
        mvc.perform(allMockDates().param("audience", "dzieci"))
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(allMockDates().param("category", "teatr,film"))
                .andExpect(jsonPath("$[*].id", contains("mock-008", "mock-017", "mock-014")));
    }

    @Test
    void oldAudienceValuesStillWork() throws Exception {
        mvc.perform(allMockDates().param("audience", "family"))
                .andExpect(jsonPath("$", hasSize(8)));
        mvc.perform(allMockDates().param("audience", "senior"))
                .andExpect(jsonPath("$", hasSize(17)));
    }

    @Test
    void rejectsInvalidParameters() throws Exception {
        mvc.perform(allMockDates().param("category", "opera"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("category")));
        mvc.perform(allMockDates().param("lat", "54.38"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("lng")));
        mvc.perform(allMockDates().param("radiusKm", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("radiusKm")));
        mvc.perform(allMockDates().param("maxPrice", "-5"))
                .andExpect(status().isBadRequest());
        mvc.perform(allMockDates().param("audience", "studenci"))
                .andExpect(status().isBadRequest());
        mvc.perform(allMockDates().param("limit", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(allMockDates().param("limit", "501"))
                .andExpect(status().isBadRequest());
        mvc.perform(allMockDates().param("timeKnown", "moze"))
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
    void importIsDisabledWithoutImportToken() throws Exception {
        // W testach IMPORT_TOKEN jest pusty -> import wyłączony (scenariusze z tokenem: EventImportApiIntegrationTest).
        mvc.perform(post("/api/admin/events/import"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IMPORT_DISABLED"));
    }

    @Test
    void searchResultIsFlatEventWithDistanceAndFallbackFlag() throws Exception {
        // Sam punkt (bez radiusKm) nie filtruje, tylko liczy distanceKm.
        mvc.perform(allMockDates().param("lat", WRZESZCZ_LAT).param("lng", WRZESZCZ_LNG))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(18)))
                .andExpect(jsonPath("$[?(@.id == 'mock-007')].distanceKm").value(contains(0.28)))
                .andExpect(jsonPath("$[?(@.id == 'mock-006')].distanceKm").value(contains(1.0)))
                .andExpect(jsonPath("$[0].fallback").value(false))
                .andExpect(jsonPath("$[0].title").exists())   // pola Event są na górnym poziomie,
                .andExpect(jsonPath("$[0].event").doesNotExist()); // a nie w zagnieżdżonym obiekcie
    }

    @Test
    void distanceIsNullWithoutStartingPoint() throws Exception {
        mvc.perform(allMockDates().param("limit", "1"))
                .andExpect(content().string(containsString("\"distanceKm\":null")))
                .andExpect(content().string(containsString("\"fallback\":false")));
    }

    @Test
    void noTimeWindowDefaultsToTodayAndStillReturnsArray() throws Exception {
        // Treść zależy od dnia uruchomienia - logikę "dziś" i zastępstwa sprawdza EventSearchFallbackTest ze stałym zegarem.
        mvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void emptyWindowReturnsNearestDayFlaggedAsFallback() throws Exception {
        // 2.12 nie ma teatru, więc wszystko, co wróci, jest zastępstwem.
        // Co dokładnie wróci, zależy od dnia uruchomienia ("nigdy przeszłość") - to sprawdza EventSearchFallbackTest.
        mvc.perform(get("/api/events")
                        .param("from", "2026-12-02T00:00:00+01:00")
                        .param("to", "2026-12-03T00:00:00+01:00")
                        .param("category", "teatr"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].fallback").value(everyItem(is(true))));
    }

    /** Okno obejmujące wszystkie dane testowe - bez from/to API zwraca tylko dzisiejsze wydarzenia. */
    static MockHttpServletRequestBuilder allMockDates() {
        return get("/api/events")
                .param("from", "2026-01-01T00:00:00+01:00")
                .param("to", "2028-01-01T00:00:00+01:00");
    }
}
