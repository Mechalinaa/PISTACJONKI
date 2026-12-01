package pl.smartapp.backend.planner;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pl.smartapp.backend.support.ApiTestSupport;
import pl.smartapp.backend.support.StubWeatherProvider;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plan dnia przez HTTP na danych dev (mock_events.json w PostgreSQL z Testcontainers), bez logowania.
 * Okna podajemy jawnie (dni 1-5.12.2026), więc wynik nie zależy od dnia uruchomienia.
 * Pogoda: StubWeatherProvider (domyślnie brak prognozy).
 */
class PlanApiIntegrationTest extends ApiTestSupport {

    @Autowired
    StubWeatherProvider weather;

    private ResultActions postJson(String url, Object body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private ResultActions postRaw(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void kubaFreeMusicEveningWithoutLogin() throws Exception {
        postJson("/api/plans", Map.of(
                "start", Map.of("district", "Wrzeszcz"),
                "from", "2026-12-01T17:30:00+01:00",
                "to", "2026-12-02T00:00:00+01:00",
                "budget", 0,
                "interests", List.of("muzyka")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", contains("mock-007")))
                .andExpect(jsonPath("$.items[?(@.type == 'event')].url", everyItem(startsWith("https://"))))
                .andExpect(jsonPath("$.items[?(@.type == 'travel')].estimated", everyItem(is(true))))
                .andExpect(jsonPath("$.items[0].type").value("travel"))
                .andExpect(jsonPath("$.items[1].price.text").value("bezpłatne"))
                .andExpect(jsonPath("$.items[1].why", startsWith("pasuje do: muzyka; bezpłatne")))
                .andExpect(jsonPath("$.request.start.district").value("Wrzeszcz"))
                .andExpect(jsonPath("$.request.from").value("2026-12-01T17:30:00+01:00"))
                .andExpect(jsonPath("$.request.maxEvents").value(4))
                .andExpect(jsonPath("$.weather").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.stats.rejected.overBudget").value(4)) // koncert 30 zł, wystawa 20 zł, spektakl 60 zł, joga 15 zł
                .andExpect(jsonPath("$.note", notNullValue()))
                .andExpect(jsonPath("$.adjustments[*].command", hasItem("zamień mock-007")));
    }

    @Test
    void nowakFamilyRainySaturdayIsAlreadyIndoor() throws Exception {
        weather.rain(85);
        try {
            postJson("/api/plans", Map.of(
                    "start", Map.of("district", "Morena"),
                    "from", "2026-12-05T10:00:00+01:00",
                    "to", "2026-12-05T19:00:00+01:00",
                    "needs", List.of("family", "stroller"),
                    "audience", "dzieci"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.request.start.district").value("Piecki-Migowo"))
                    .andExpect(jsonPath("$.weather.rainRisk").value("high"))
                    .andExpect(jsonPath("$.weather.source", startsWith("https://api.open-meteo.com/")))
                    // teatrzyk i warsztaty są pod dachem wg źródła; jarmark (plener) nie trafia ani do planu, ani do zamienników
                    .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", contains("mock-014", "mock-015")))
                    .andExpect(jsonPath("$.items[?(@.type == 'event')].indoor", everyItem(is(true))))
                    .andExpect(jsonPath("$.planB.rainVariant").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.planB.replacements[*].alternatives[*].eventId", not(hasItem("mock-016"))));
        } finally {
            weather.reset();
        }
    }

    @Test
    void krystynaRainyAfternoonGetsIndoorVariant() throws Exception {
        weather.rain(60);
        try {
            postJson("/api/plans", Map.of(
                    "start", Map.of("district", "Orunia"),
                    "from", "2026-12-01T13:00:00+01:00",
                    "to", "2026-12-01T19:00:00+01:00",
                    "needs", List.of("slowWalk"),
                    "budget", 20,
                    "audience", "seniorzy"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.weather.rainRisk").value("medium"))
                    // spacer po Oruni (plener) + kawa i planszówki; przy deszczu spacer zastępuje wystawa pod dachem
                    .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", contains("mock-004", "mock-005")))
                    .andExpect(jsonPath("$.planB.rainVariant.indoorConfirmed").value(true))
                    .andExpect(jsonPath("$.planB.rainVariant.items[?(@.type == 'event')].eventId", contains("mock-010", "mock-005")))
                    .andExpect(jsonPath("$.planB.rainVariant.items[?(@.type == 'event')].indoor", everyItem(is(true))));
        } finally {
            weather.reset();
        }
    }

    @Test
    void adjustNoEveningAndUnknownCommand() throws Exception {
        String body = postJson("/api/plans", Map.of(
                "start", Map.of("district", "Orunia"),
                "from", "2026-12-01T13:00:00+01:00",
                "to", "2026-12-01T21:00:00+01:00",
                "needs", List.of("slowWalk")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Object request = JsonPath.read(body, "$.request");

        postJson("/api/plans/adjust", Map.of("request", request, "command", "bez wieczoru"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.to").value("2026-12-01T18:00:00+01:00"))
                .andExpect(jsonPath("$.request.needs", contains("slowWalk")));

        postJson("/api/plans/adjust", Map.of("request", request, "command", "zrób coś fajnego"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_COMMAND"))
                .andExpect(jsonPath("$.supportedCommands", hasItem("bez wieczoru")));
    }

    @Test
    void validationErrorsAreProblemDetails() throws Exception {
        postJson("/api/plans", Map.of("start", Map.of("lat", 54.3)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_START"));

        postJson("/api/plans", Map.of("from", "2026-12-01T18:00:00+01:00", "to", "2026-12-01T12:00:00+01:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIME_WINDOW"))
                .andExpect(jsonPath("$.status").value(400));

        postJson("/api/plans", Map.of("start", Map.of("district", "Zaspie")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_DISTRICT"))
                .andExpect(jsonPath("$.didYouMean", hasItem("Zaspa")));

        postJson("/api/plans", Map.of("maxEvents", 9, "start", Map.of("lat", 120, "lng", 18.6)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasItem(startsWith("maxEvents"))))
                .andExpect(jsonPath("$.errors", hasItem(startsWith("start.lat"))));

        postRaw("/api/plans", "{\"from\": \"wczoraj\"}")
                .andExpect(status().isBadRequest());

        postJson("/api/plans/adjust", Map.of("command", "bliżej"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasItem(startsWith("request"))));
    }

    @Test
    void agentMakePlanToolIsPublicAndFlat() throws Exception {
        postRaw("/api/agent/plans", "{\"district\": \"Zaspie\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.didYouMean", hasItem("Zaspa")))
                .andExpect(jsonPath("$.items").isEmpty());

        // jutro do północy - zawsze przyszłe okno, niezależnie od dnia uruchomienia testów
        postRaw("/api/agent/plans", "{\"district\": \"Zaspa\", \"date\": \"tomorrow\", \"fromHour\": 10, \"toHour\": \"24\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.spoken", notNullValue()))
                .andExpect(jsonPath("$.nextParams.district").value("Zaspa"))
                .andExpect(jsonPath("$.nextParams.fromHour").value("10:00"))
                .andExpect(jsonPath("$.nextParams.toHour").value("24"))
                .andExpect(jsonPath("$.note", startsWith("Czytaj spoken")));

        postRaw("/api/agent/plans", "{\"fromHour\": \"wieczorem\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", startsWith("fromHour musi być godziną")));
    }
}
