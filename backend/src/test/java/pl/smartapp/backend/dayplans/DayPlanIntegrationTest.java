package pl.smartapp.backend.dayplans;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pl.smartapp.backend.auth.AgentSessionTokens;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plan dnia: generowanie przez agenta (szkic), akceptacja, odczyt, edycja, usuwanie i autoryzacja.
 * Dane dev (mock_events.json): sobota 5.12.2026 – 11:00 teatrzyk (15 zł), 13:00 warsztaty, 16:00 jarmark.
 */
class DayPlanIntegrationTest extends ApiTestSupport {

    private static final String DATE = "2026-12-05";

    @Autowired
    AgentSessionTokens agentSessions;

    private ResultActions agentPost(String url, String token, Object body) throws Exception {
        return mvc.perform(post(url).header("X-Agent-Session", token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private String generate(String token, Map<String, Object> body) throws Exception {
        String response = agentPost("/api/agent/day-plans/generate", token, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.planId");
    }

    @Test
    void generateIsDraftAndSaveAccepts() throws Exception {
        User ania = register("Ania");
        String token = agentSessions.issue(ania.id());

        String response = agentPost("/api/agent/day-plans/generate", token,
                Map.of("date", DATE, "fromHour", "9", "toHour", "21", "notes", "chce coś spokojnego"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.from").value("09:00"))
                .andExpect(jsonPath("$.to").value("21:00"))
                .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", hasItem(startsWith("mock-"))))
                .andExpect(jsonPath("$.items[?(@.type == 'meal')].title", hasItem("Śniadanie")))
                .andExpect(jsonPath("$.spoken", startsWith("Propozycja planu na")))
                .andReturn().getResponse().getContentAsString();
        String planId = JsonPath.read(response, "$.planId");
        assertNoOverlaps(JsonPath.read(response, "$.items[*].time"));

        // szkic jest widoczny, ale nie jest zaakceptowany
        perform(get("/api/day-plans").param("date", DATE), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(planId))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.summary", startsWith("Z rozmowy: chce coś spokojnego")));

        agentPost("/api/agent/day-plans", token, Map.of("planId", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        perform(get("/api/day-plans/" + planId), ania)
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.activityCount").isNumber());

        mvc.perform(get("/api/agent/day-plans").param("date", DATE).header("X-Agent-Session", token))
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void modificationByPlanIdKeepsParametersAndAcceptingReplacesPreviousPlan() throws Exception {
        User ania = register("Ania");
        String token = agentSessions.issue(ania.id());
        String first = generate(token, Map.of("date", DATE, "fromHour", "9", "toHour", "21"));
        agentPost("/api/agent/day-plans", token, Map.of("planId", first)).andExpect(status().isOk());

        // „zacznij dwie godziny później” – reszta parametrów z zapisanego planu
        String response = agentPost("/api/agent/day-plans/generate", token, Map.of("planId", first, "fromHour", "11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(DATE))
                .andExpect(jsonPath("$.from").value("11:00"))
                .andExpect(jsonPath("$.to").value("21:00"))
                .andReturn().getResponse().getContentAsString();
        String second = JsonPath.read(response, "$.planId");
        assertThat(second).isNotEqualTo(first);

        // zaakceptowany plan zostaje, dopóki nowa propozycja nie zostanie zaakceptowana
        perform(get("/api/day-plans").param("date", DATE), ania).andExpect(jsonPath("$.id").value(first));
        agentPost("/api/agent/day-plans", token, Map.of("planId", second)).andExpect(status().isOk());
        perform(get("/api/day-plans").param("date", DATE), ania).andExpect(jsonPath("$.id").value(second));
        perform(get("/api/day-plans/" + first), ania).andExpect(status().isNotFound());
    }

    @Test
    void budgetIsRespected() throws Exception {
        User ania = register("Ania");
        String token = agentSessions.issue(ania.id());
        String response = agentPost("/api/agent/day-plans/generate", token,
                Map.of("date", DATE, "fromHour", "9", "toHour", "21", "budget", "0"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // budżet 0 zł: teatrzyk za 15 zł nie może trafić do planu
        List<String> eventIds = JsonPath.read(response, "$.items[?(@.type == 'event')].eventId");
        assertThat(eventIds).isNotEmpty().doesNotContain("mock-014");
        assertThat((String) JsonPath.read(response, "$.totalCost")).isEqualTo("bezpłatne");
    }

    @Test
    void editRecalculatesCostAndRejectsConflicts() throws Exception {
        User ania = register("Ania");
        String token = agentSessions.issue(ania.id());
        String planId = generate(token, Map.of("date", DATE, "fromHour", "9", "toHour", "21"));

        // dodajemy własny punkt z kosztem 12 zł na koniec dnia, bez nakładania
        List<Map<String, Object>> items = currentItems(ania, planId);
        Map<String, Object> coffee = new java.util.HashMap<>(Map.of("type", "OTHER", "title", "Kawa z przyjaciółką",
                "startTime", "20:15", "endTime", "20:45", "estimatedCost", 12));
        items.add(coffee);
        String updated = perform(put("/api/day-plans/" + planId), ania, Map.of("status", "ACCEPTED", "items", items))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andReturn().getResponse().getContentAsString();
        Number total = JsonPath.read(updated, "$.totalEstimatedCost");
        assertThat(total.doubleValue()).isGreaterThanOrEqualTo(12);

        // nakładanie się punktów = 400 z opisem
        coffee.put("startTime", "08:00");
        coffee.put("endTime", "23:00");
        perform(put("/api/day-plans/" + planId), ania, Map.of("items", items))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DAY_PLAN_INVALID"));

        // wydarzenie poza jego rzeczywistymi godzinami = 400
        List<Map<String, Object>> moved = currentItems(ania, planId);
        Map<String, Object> event = moved.stream().filter(i -> "EVENT".equals(i.get("type"))).findFirst().orElseThrow();
        event.put("startTime", "06:00");
        event.put("endTime", "06:30");
        perform(put("/api/day-plans/" + planId), ania, Map.of("items", List.of(event)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.containsString("wydarzenie trwa")));
    }

    @Test
    void plansAreVisibleOnlyToTheirOwner() throws Exception {
        User ania = register("Ania");
        User obcy = register("Obcy");
        String planId = generate(agentSessions.issue(ania.id()), Map.of("date", DATE, "fromHour", "9", "toHour", "21"));

        perform(get("/api/day-plans/" + planId), obcy).andExpect(status().isNotFound());
        perform(put("/api/day-plans/" + planId), obcy, Map.of("items", List.of())).andExpect(status().isNotFound());
        perform(delete("/api/day-plans/" + planId), obcy).andExpect(status().isNotFound());
        // agent obcej osoby nie zaakceptuje cudzego planu
        agentPost("/api/agent/day-plans", agentSessions.issue(obcy.id()), Map.of("planId", planId))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/day-plans/" + planId)).andExpect(status().isUnauthorized());

        perform(delete("/api/day-plans/" + planId), ania).andExpect(status().isNoContent());
        perform(get("/api/day-plans/" + planId), ania).andExpect(status().isNotFound());
    }

    @Test
    void agentWithoutConversationTokenCannotSaveAnything() throws Exception {
        mvc.perform(post("/api/agent/day-plans/generate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AGENT_SESSION_REQUIRED"));
        mvc.perform(get("/api/agent/me/preferences")).andExpect(status().isUnauthorized());
    }

    @Test
    void preferencesComeFromOwnProfile() throws Exception {
        User ania = register("Ania");
        updateProfile(ania, Map.of("displayName", "Ania", "labels", List.of("interest.muzyka"), "maxBudget", 50,
                "languages", List.of("pl"))).andExpect(status().isOk());
        mvc.perform(get("/api/agent/me/preferences").header("X-Agent-Session", agentSessions.issue(ania.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ania"))
                .andExpect(jsonPath("$.maxBudget").value(50))
                .andExpect(jsonPath("$.interests.length()").value(1));
    }

    private List<Map<String, Object>> currentItems(User user, String planId) throws Exception {
        String body = perform(get("/api/day-plans/" + planId), user).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(body, "$.items");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Map<String, Object> copy = new java.util.HashMap<>(item);
            copy.remove("id");
            copy.remove("orderIndex");
            copy.values().removeIf(java.util.Objects::isNull);
            result.add(copy);
        }
        return result;
    }

    /** "09:00–10:00" itd. w kolejności – każdy punkt zaczyna się nie wcześniej niż kończy poprzedni. */
    private static void assertNoOverlaps(List<String> times) {
        String previousEnd = "00:00";
        for (String time : times) {
            String[] parts = time.split("–");
            assertThat(parts[0]).isGreaterThanOrEqualTo(previousEnd);
            previousEnd = parts[1];
        }
    }
}
