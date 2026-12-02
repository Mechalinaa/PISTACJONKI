package pl.smartapp.backend.events;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pl.smartapp.backend.TestcontainersConfiguration;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/admin/events/import i GET /api/events/sources przez cały stos: filtr tokenu -> kontroler -> serwis
 * -> PostgreSQL (Testcontainers).
 *
 * Własne properties = osobny kontekst Springa (i osobny kontener), więc ustawiony token nie wpływa na inne testy.
 * Profil dev wczytuje mock_events.json (źródło "mock") - testy używają własnych źródeł (ita, itb, ...)
 * i dat w 2030 r., a po każdym teście sprzątają wszystko poza mockiem.
 */
@SpringBootTest(properties = {
        "app.import.token=" + EventImportApiIntegrationTest.TOKEN,
        "app.import.max-body-size=200KB",
        "app.events.source-priority=itb,ita"}) // itb = "źródło pierwotne", ita = "agregator"
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EventImportApiIntegrationTest {

    static final String TOKEN = "test-import-token-123";
    private static final String IMPORT = "/api/admin/events/import";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from events where source_key <> 'mock'");
        jdbc.update("delete from event_imports");
    }

    // ---------- autoryzacja ----------

    @Test
    void missingTokenIs401() throws Exception {
        mvc.perform(post(IMPORT).contentType(MediaType.APPLICATION_JSON).content(batch("ita", RANGE_JAN)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_IMPORT_TOKEN"));
    }

    @Test
    void wrongTokenIs401() throws Exception {
        mvc.perform(post(IMPORT).header("X-Import-Token", "zly-token")
                        .contentType(MediaType.APPLICATION_JSON).content(batch("ita", RANGE_JAN)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userJwtDoesNotOpenAdmin() throws Exception {
        // Bearer z głównego łańcucha nic tu nie znaczy - admin zna tylko X-Import-Token.
        mvc.perform(post(IMPORT).header("Authorization", "Bearer cokolwiek")
                        .contentType(MediaType.APPLICATION_JSON).content(batch("ita", RANGE_JAN)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void goodTokenImports() throws Exception {
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ita"))
                .andExpect(jsonPath("$.inserted").value(1))
                .andExpect(jsonPath("$.updated").value(0))
                .andExpect(jsonPath("$.removed").value(0))
                .andExpect(jsonPath("$.rejected", hasSize(0)));
    }

    @Test
    void otherAdminPathsAreForbiddenEvenWithToken() throws Exception {
        mvc.perform(get("/api/admin/events/import").header("X-Import-Token", TOKEN))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/cokolwiek").header("X-Import-Token", TOKEN))
                .andExpect(status().isForbidden());
    }

    // ---------- body ----------

    @Test
    void invalidBodyIs400() throws Exception {
        importBatch("{\"source\":\"ita\",\"events\":[]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IMPORT_BODY"))
                .andExpect(jsonPath("$.errors", hasSize(2))); // fetchedAt i range
        importBatch("to nie json").andExpect(status().isBadRequest());
        importBatch("[]").andExpect(status().isBadRequest());
        importBatch(batch("GAK!", RANGE_JAN)).andExpect(status().isBadRequest());
        importBatch(batch("ita", "\"from\":\"2030-01-20\",\"to\":\"2030-01-10\"")).andExpect(status().isBadRequest());
    }

    @Test
    void tooLargeBodyIs413() throws Exception {
        // Limit w tym teście: 200 KB.
        String big = batch("ita", RANGE_JAN).replace("\"events\":[]",
                "\"padding\":\"" + "x".repeat(250 * 1024) + "\",\"events\":[]");
        importBatch(big).andExpect(status().isContentTooLarge());
    }

    // ---------- upsert ----------

    @Test
    void sameBatchTwiceUpdatesWithoutDuplicates() throws Exception {
        String body = batch("ita", RANGE_JAN, event("ita-1", JAN_15), event("ita-2", JAN_15));
        importBatch(body).andExpect(jsonPath("$.inserted").value(2));

        importBatch(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(0))
                .andExpect(jsonPath("$.updated").value(2))
                .andExpect(jsonPath("$.removed").value(0));
        assertThat(countBySource("ita")).isEqualTo(2);
    }

    // ---------- usuwanie nieaktualnych ----------

    @Test
    void eventMissingFromBatchIsRemovedOnlyWithinSourceAndRange() throws Exception {
        importBatch(batch("ita", "\"from\":\"2030-01-10\",\"to\":\"2030-01-31\"",
                event("ita-keep", JAN_15),
                event("ita-gone", JAN_15),
                event("ita-last-day", "2030-01-20T23:30:00+01:00"),  // ostatni dzień zakresu (to włącznie)
                event("ita-after", "2030-01-21T00:30:00+01:00"),     // dzień po zakresie drugiej paczki
                event("ita-later", "2030-01-25T18:00:00+01:00")))
                .andExpect(jsonPath("$.inserted").value(5));
        importBatch(batch("itb", RANGE_JAN, event("itb-1", JAN_15))).andExpect(status().isOk());

        // Druga paczka ita: zakres 10-20 stycznia, bez ita-gone i ita-last-day.
        importBatch(batch("ita", RANGE_JAN, event("ita-keep", JAN_15)))
                .andExpect(jsonPath("$.updated").value(1))
                .andExpect(jsonPath("$.removed").value(2));

        assertThat(idsBySource("ita")).containsExactlyInAnyOrder("ita-keep", "ita-after", "ita-later");
        assertThat(idsBySource("itb")).containsExactly("itb-1"); // inne źródło nietknięte
        assertThat(countBySource("mock")).isEqualTo(18);
    }

    @Test
    void multiDayEventStartedBeforeRangeIsRemovedWhenReplacedByOccurrences() throws Exception {
        // Przedział bez godziny (zaczęty przed zakresem), który scraper zastąpił pojedynczymi wystąpieniami.
        String interval = event("ita-series", "2030-01-05T00:00:00+01:00")
                .replace("\"end\":null", "\"end\":\"2030-01-18T23:59:00+01:00\"")
                .replace("\"timeKnown\":true", "\"timeKnown\":false");
        String endedBefore = event("ita-old", "2030-01-02T10:00:00+01:00")
                .replace("\"end\":null", "\"end\":\"2030-01-03T12:00:00+01:00\"");
        importBatch(batch("ita", "\"from\":\"2030-01-01\",\"to\":\"2030-01-31\"", interval, endedBefore))
                .andExpect(jsonPath("$.inserted").value(2));

        importBatch(batch("ita", RANGE_JAN, event("ita-series-2030-01-15", JAN_15)))
                .andExpect(jsonPath("$.inserted").value(1))
                .andExpect(jsonPath("$.removed").value(1));

        // Przedział trwał w zakresie -> usunięty; wydarzenie zakończone przed zakresem zostaje.
        assertThat(idsBySource("ita")).containsExactlyInAnyOrder("ita-series-2030-01-15", "ita-old");
    }

    @Test
    void rejectedEventIsNotRemovedFromDatabase() throws Exception {
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15), event("ita-2", JAN_15)));

        // ita-2 przyszło, ale tym razem z błędem - źródło go nie usunęło, więc nie kasujemy starej wersji.
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15),
                event("ita-2", JAN_15).replace("\"category\":\"spotkanie\"", "\"category\":\"opera\"")))
                .andExpect(jsonPath("$.removed").value(0))
                .andExpect(jsonPath("$.rejected[0].id").value("ita-2"));
        assertThat(idsBySource("ita")).containsExactlyInAnyOrder("ita-1", "ita-2");
    }

    // ---------- walidacja per wydarzenie ----------

    @Test
    void invalidEventAndForeignPrefixAreRejectedRestIsSaved() throws Exception {
        String mockTitle = jdbc.queryForObject("select title from events where id = 'mock-001'", String.class);
        importBatch(batch("ita", RANGE_JAN,
                event("ita-1", JAN_15),
                event("ita-2", "jutro wieczorem"),
                event("itb-3", JAN_15),       // wydarzenie innego źródła w paczce ita
                event("mock-001", JAN_15)))   // próba nadpisania wydarzenia innego źródła
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(1))
                .andExpect(jsonPath("$.rejected[*].index", containsInAnyOrder(1, 2, 3)))
                .andExpect(jsonPath("$.rejected[1].id").value("itb-3"))
                .andExpect(jsonPath("$.rejected[1].errors[0]", startsWith("id: musi zaczynać się od 'ita-'")))
                .andExpect(jsonPath("$.rejected[1].reason", startsWith("id: musi zaczynać się od 'ita-'")));

        assertThat(idsBySource("ita")).containsExactly("ita-1");
        assertThat(countBySource("itb")).isZero();
        assertThat(jdbc.queryForObject("select title from events where id = 'mock-001'", String.class))
                .isEqualTo(mockTitle); // wydarzenie innego źródła nienadpisane
    }

    // ---------- zabezpieczenie przed pustą paczką ----------

    @Test
    void emptyBatchOverNonEmptyRangeIs409UnlessAllowEmpty() throws Exception {
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15), event("ita-2", JAN_15)));

        importBatch(batch("ita", RANGE_JAN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPTY_IMPORT"))
                .andExpect(jsonPath("$.wouldRemove").value(2))
                .andExpect(jsonPath("$.detail", containsString("allowEmpty=true")));
        assertThat(countBySource("ita")).isEqualTo(2);

        // Paczka z samymi odrzuconymi wydarzeniami też ma 0 poprawnych -> ta sama ochrona.
        importBatch(batch("ita", RANGE_JAN, event("ita-x", "zła data"))).andExpect(status().isConflict());

        mvc.perform(withToken(post(IMPORT).param("allowEmpty", "true")).content(batch("ita", RANGE_JAN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed").value(2));
        assertThat(countBySource("ita")).isZero();
    }

    @Test
    void emptyBatchOverEmptyRangeIsFine() throws Exception {
        importBatch(batch("ita", RANGE_JAN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed").value(0));
    }

    // ---------- null ----------

    @Test
    void nullPriceAndAccessibilitySurviveImportAndRead() throws Exception {
        String withNulls = event("ita-null", JAN_15).replace("\"accessibility\":{\"wheelchair\":null}",
                "\"accessibility\":null");
        importBatch(batch("ita", RANGE_JAN, withNulls)).andExpect(jsonPath("$.inserted").value(1));

        mvc.perform(get("/api/events/ita-null"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "\"price\":{\"min\":null,\"max\":null,\"currency\":\"PLN\",\"isFree\":null,\"raw\":null}")))
                .andExpect(jsonPath("$.accessibility.wheelchair").value(nullValue()))
                .andExpect(jsonPath("$.accessibility.stepFree").value(nullValue()))
                .andExpect(jsonPath("$.indoor").value(nullValue()))
                .andExpect(jsonPath("$.registrationRequired").value(nullValue()));
    }

    // ---------- godziny otwarcia (EVENT_SCHEMA v4) ----------

    @Test
    void openingHoursSurviveImportAndAreReturnedByGetAndSearch() throws Exception {
        String exhibition = event("ita-oh", "2030-01-10T00:00:00+01:00")
                .replace("\"end\":null", "\"end\":\"2030-01-20T23:59:00+01:00\"")
                .replace("\"category\":\"spotkanie\"", "\"category\":\"wystawa\"")
                .replace("\"timeKnown\":true", "\"timeKnown\":false,"
                        + "\"openingHours\":{\"from\":\"10:00\",\"to\":\"17:00\",\"days\":null,\"text\":\"godz. 10:00 - 17:00\"}");
        importBatch(batch("ita", RANGE_JAN, exhibition, event("ita-plain", JAN_15)))
                .andExpect(jsonPath("$.inserted").value(2))
                .andExpect(jsonPath("$.rejected", hasSize(0)));

        mvc.perform(get("/api/events/ita-oh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeKnown").value(false))
                .andExpect(jsonPath("$.openingHours.from").value("10:00"))
                .andExpect(jsonPath("$.openingHours.to").value("17:00"))
                .andExpect(jsonPath("$.openingHours.text").value("godz. 10:00 - 17:00"))
                // days: null = źródło nie mówi, w które dni - klucz jest, wartość null (nie [])
                .andExpect(content().string(containsString("\"days\":null")));
        mvc.perform(get("/api/events/ita-plain"))
                .andExpect(content().string(containsString("\"openingHours\":null")));
        searchJan15().andExpect(jsonPath("$[?(@.id == 'ita-oh')].openingHours.from", contains("10:00")));
    }

    // ---------- duplikaty ----------

    @Test
    void sameEventFromTwoSourcesIsListedOnceFromPreferredSource() throws Exception {
        // ita ("agregator") przychodzi pierwsze - po imporcie itb ("źródło pierwotne") jego kopia ma zniknąć z listy.
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15, "Slam w Blokowisku | Koniec!", "GAK. Plama"),
                event("ita-other", JAN_15, "Zupełnie inne spotkanie", "GAK. Plama")));
        importBatch(batch("itb", RANGE_JAN, event("itb-1", JAN_15, "Slam w Blokowisku - Koniec", "GAK Plama")));

        searchJan15()
                .andExpect(jsonPath("$[*].id", containsInAnyOrder("itb-1", "ita-other")));
        assertThat(duplicateOf("ita-1")).isEqualTo("itb-1");

        // Kopia nie znika z bazy: link do niej (np. zapamiętany przez agenta) dalej działa.
        mvc.perform(get("/api/events/ita-1")).andExpect(status().isOk());
    }

    @Test
    void reimportOfDuplicateKeepsItHidden() throws Exception {
        importBatch(batch("itb", RANGE_JAN, event("itb-1", JAN_15, "Slam w Blokowisku", "Plama")));
        String ita = batch("ita", RANGE_JAN, event("ita-1", JAN_15, "Slam w Blokowisku", "Plama"));
        importBatch(ita);

        // Upsert nadpisuje rekord bez duplicate_of (scraper go nie wysyła) - przeliczenie musi je przywrócić.
        importBatch(ita).andExpect(jsonPath("$.updated").value(1));

        assertThat(duplicateOf("ita-1")).isEqualTo("itb-1");
        searchJan15().andExpect(jsonPath("$[*].id", contains("itb-1")));
    }

    @Test
    void duplicateReappearsWhenMainEventIsRemoved() throws Exception {
        importBatch(batch("itb", RANGE_JAN, event("itb-1", JAN_15, "Slam w Blokowisku", "Plama")));
        importBatch(batch("ita", RANGE_JAN, event("ita-1", JAN_15, "Slam w Blokowisku", "Plama")));
        assertThat(duplicateOf("ita-1")).isEqualTo("itb-1");

        // itb usuwa wydarzenie (nie ma go w kolejnej paczce) - wersja z ita jest teraz jedyną i ma się pokazać.
        importBatch(batch("itb", RANGE_JAN, event("itb-2", JAN_15, "Zupełnie inne spotkanie", "Plama")))
                .andExpect(jsonPath("$.removed").value(1));

        assertThat(duplicateOf("ita-1")).isNull();
        searchJan15().andExpect(jsonPath("$[*].id", containsInAnyOrder("ita-1", "itb-2")));
    }

    @Test
    void sameTitleInDifferentVenuesIsNotDuplicate() throws Exception {
        importBatch(batch("ita", RANGE_JAN,
                event("ita-1", JAN_15, "Mój pies Barry - mikołajkowe seanse", "Helios Forum"),
                event("ita-2", JAN_15, "Mój pies Barry - mikołajkowe seanse", "Helios Metropolia")));

        searchJan15().andExpect(jsonPath("$[*].id", containsInAnyOrder("ita-1", "ita-2")));
    }

    // ---------- GET /api/events/sources ----------

    @Test
    void sourcesReportCountsAndDates() throws Exception {
        importBatch(batch("ita", "\"from\":\"2020-01-01\",\"to\":\"2030-12-31\"",
                event("ita-past", "2020-01-15T18:00:00+01:00"),
                event("ita-future-1", JAN_15),
                event("ita-future-2", "2030-06-15T18:00:00+02:00")));

        String json = mvc.perform(get("/api/events/sources"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<String> sources = JsonPath.read(json, "$[*].source");
        assertThat(sources).containsExactly("ita", "mock"); // alfabetycznie
        assertThat((Integer) JsonPath.read(json, "$[0].count")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(json, "$[0].upcomingCount")).isEqualTo(2);
        assertThat((String) JsonPath.read(json, "$[0].name")).isEqualTo("Źródło ita");
        assertThat((String) JsonPath.read(json, "$[0].lastFetchedAt")).isEqualTo("2030-01-01T12:00:00+01:00");
        assertThat((String) JsonPath.read(json, "$[0].lastImportedAt")).matches(".*[+]0[12]:00");
        assertThat((Integer) JsonPath.read(json, "$[1].count")).isEqualTo(18);
        assertThat((String) JsonPath.read(json, "$[1].lastImportedAt")).isNotNull(); // mock: bez dziennika
    }

    @Test
    void sourceWithOnlyEmptyImportIsListedWithZeroCount() throws Exception {
        importBatch(batch("itc", RANGE_JAN)).andExpect(status().isOk());
        mvc.perform(get("/api/events/sources"))
                .andExpect(jsonPath("$[?(@.source == 'itc')].count", contains(0)))
                .andExpect(jsonPath("$[?(@.source == 'itc')].name", contains(nullValue())));
    }

    // ---------- prawdziwe dane ----------

    @Test
    void realGakFileImportsWithoutRejections() throws Exception {
        String gak = new ClassPathResource("import/events_gak.json").getContentAsString(StandardCharsets.UTF_8);
        importBatch(gak)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("gak"))
                .andExpect(jsonPath("$.inserted").value(28))
                .andExpect(jsonPath("$.rejected", hasSize(0)));

        // Ponowny push tego samego pliku (np. --push-file) - bez duplikatów i bez usuwania.
        importBatch(gak)
                .andExpect(jsonPath("$.inserted").value(0))
                .andExpect(jsonPath("$.updated").value(28))
                .andExpect(jsonPath("$.removed").value(0));
        assertThat(countBySource("gak")).isEqualTo(28);

        // Każde wydarzenie ma link do źródła i wraca w strefie Europe/Warsaw.
        mvc.perform(get("/api/events/gak-30067"))
                .andExpect(jsonPath("$.url", startsWith("https://")))
                .andExpect(jsonPath("$.start").value("2026-03-04T00:00:00+01:00"))
                .andExpect(jsonPath("$.timeKnown").value(false));
    }

    // ---------- pomocnicze ----------

    private static final String RANGE_JAN = "\"from\":\"2030-01-10\",\"to\":\"2030-01-20\"";
    private static final String JAN_15 = "2030-01-15T18:00:00+01:00";

    private ResultActions importBatch(String body) throws Exception {
        return mvc.perform(withToken(post(IMPORT)).content(body));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) {
        return request.header("X-Import-Token", TOKEN).contentType(MediaType.APPLICATION_JSON);
    }

    private static String batch(String source, String range, String... events) {
        return """
                {"source":"%s","fetchedAt":"2030-01-01T12:00:00+01:00","range":{%s},"events":[%s]}"""
                .formatted(source, range, String.join(",", events));
    }

    /** Minimalne poprawne wydarzenie (EVENT_SCHEMA.md) z nullami tam, gdzie źródło nic nie podaje. */
    private static String event(String id, String start) {
        String source = id.substring(0, id.indexOf('-'));
        return """
                {"id":"%s","title":"Wydarzenie %s","description":null,"category":"spotkanie","tags":[],
                 "start":"%s","end":null,
                 "venue":{"name":"Klub","address":null,"district":null,"lat":null,"lng":null},
                 "price":{"min":null,"max":null,"currency":"PLN","isFree":null,"raw":null},
                 "indoor":null,"audience":{"ageMin":null,"familyFriendly":null,"seniorFriendly":null,"groups":[]},
                 "languages":[],"accessibility":{"wheelchair":null},"registrationRequired":null,
                 "source":{"name":"Źródło %s","url":"https://example.com"},
                 "url":"https://example.com/%s","fetchedAt":"2030-01-01T12:00:00+01:00","timeKnown":true}"""
                .formatted(id, source, start, source, id);
    }

    /** Jak {@link #event(String, String)}, ale z własnym tytułem i miejscem - pod testy duplikatów. */
    private static String event(String id, String start, String title, String venueName) {
        return event(id, start)
                .replace("\"title\":\"Wydarzenie " + id.substring(0, id.indexOf('-')) + "\"",
                        "\"title\":\"" + title + "\"")
                .replace("\"venue\":{\"name\":\"Klub\"", "\"venue\":{\"name\":\"" + venueName + "\"");
    }

    /** Wyszukiwanie w dniu JAN_15 (mock ma daty w 2026 r., więc tu go nie ma). */
    private ResultActions searchJan15() throws Exception {
        return mvc.perform(get("/api/events")
                        .param("from", "2030-01-15T00:00:00+01:00")
                        .param("to", "2030-01-16T00:00:00+01:00"))
                .andExpect(status().isOk());
    }

    private String duplicateOf(String id) {
        return jdbc.queryForObject("select duplicate_of from events where id = ?", String.class, id);
    }

    private long countBySource(String source) {
        return jdbc.queryForObject("select count(*) from events where source_key = ?", Long.class, source);
    }

    private List<String> idsBySource(String source) {
        return new ArrayList<>(jdbc.queryForList("select id from events where source_key = ?", String.class, source));
    }
}
