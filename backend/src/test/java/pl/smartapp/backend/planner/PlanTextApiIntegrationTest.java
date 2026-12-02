package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pl.smartapp.backend.support.ApiTestSupport;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/plans/text przez HTTP na danych dev (mock_events.json w PostgreSQL z Testcontainers), bez logowania.
 * Pani Krystyna: Orunia, laska, do 20 zł, wt 1.12 13-19 -> spacer po Oruni + kawa i planszówki (jak w PlanApiIntegrationTest).
 */
class PlanTextApiIntegrationTest extends ApiTestSupport {

    private static final Map<String, Object> KRYSTYNA = Map.of(
            "start", Map.of("district", "Orunia"),
            "from", "2026-12-01T13:00:00+01:00",
            "to", "2026-12-01T19:00:00+01:00",
            "needs", List.of("slowWalk"),
            "budget", 20,
            "audience", "seniorzy");

    private ResultActions postText(String query, Object body) throws Exception {
        return mvc.perform(post("/api/plans/text" + query).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void smsIsDefaultPlainTextUtf8WithoutLogin() throws Exception {
        String sms = body(postText("", KRYSTYNA)
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/plain;charset=UTF-8")));

        assertThat(sms).startsWith("Gdańsk na dziś, wt 1.12:\n")
                .contains("14:00–15:30 Spacer z przewodnikiem po Oruni – Park Oruński – wejście główne, Orunia, Gdańsk (bezpłatne)")
                .contains("Popołudnie przy kawie i grach planszowych")
                .contains("(szacunek)")
                .endsWith("Szczegóły: https://example.com/mock/event/004")
                .doesNotContain("{", "\"items\"");
        assertThat(sms.length()).isLessThanOrEqualTo(PlanTextFormatter.SMS_LIMIT);
    }

    @Test
    void printHasAccessibilityFromDataAndRouteLinks() throws Exception {
        String print = body(mvc.perform(post("/api/plans/text?format=print").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_PLAIN).content(json(KRYSTYNA)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/plain;charset=UTF-8")));

        assertThat(print).contains(
                "Wtorek, 1 grudnia 2026, 13:00–19:00",
                "Start: Orunia-Św. Wojciech-Lipce",
                "Dostępność (wg źródła): dostęp dla wózków: nie; bez schodów: nie; pozostałe: brak danych",
                "Dostępność (wg źródła): dostęp dla wózków: tak; bez schodów: tak; toaleta dostępna: tak; pozostałe: brak danych",
                "Trasa: https://www.google.com/maps/dir/",
                "Źródło: https://example.com/mock/event/004",
                "Pogoda: brak prognozy");
    }

    @Test
    void unknownFormatAndBadRequestAreProblemDetails() throws Exception {
        postText("?format=fax", KRYSTYNA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        postText("", Map.of("from", "2026-12-01T18:00:00+01:00", "to", "2026-12-01T12:00:00+01:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIME_WINDOW"));
    }
}
