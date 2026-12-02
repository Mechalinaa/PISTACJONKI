package pl.smartapp.backend.planner;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plan dla profilu lub grupy (profileIds / groupId w POST /api/plans) na danych dev (mock_events.json).
 * Okno 1.12.2026 17:30-24:00 z Wrzeszcza: anonimowo plan ma koncert mock-007 (stepFree = false w źródle).
 */
class PlanProfileIntegrationTest extends ApiTestSupport {

    private User ania;
    private UUID daughter;
    private UUID group;

    @BeforeEach
    void setUp() throws Exception {
        ania = register("Ania");
        giveConsent(ania);
        updateProfile(ania, Map.of("displayName", "Ania", "birthYear", 1985,
                "labels", List.of("interest.muzyka", "need.stroller")))
                .andExpect(status().isOk());
        daughter = createDependent(ania, Map.of("displayName", "Zosia", "relation", "CHILD",
                "birthYear", currentYear() - 4, "labels", List.of("interest.muzyka")));
        group = createGroup(ania, "Nowakowie");
        addToGroup(ania, group, daughter);
    }

    private static Map<String, Object> eveningInWrzeszcz(Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "start", Map.of("district", "Wrzeszcz"),
                "from", "2026-12-01T17:30:00+01:00",
                "to", "2026-12-02T00:00:00+01:00",
                "budget", 0,
                "interests", List.of("muzyka")));
        body.putAll(extra);
        return body;
    }

    @Test
    void anonymousPlanIsUnchanged() throws Exception {
        mvc.perform(post("/api/plans").contentType(MediaType.APPLICATION_JSON).content(json(eveningInWrzeszcz(Map.of()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", contains("mock-007")))
                .andExpect(jsonPath("$.personalizedFor").value(nullValue()))
                .andExpect(jsonPath("$.request.profileIds").value(nullValue()))
                .andExpect(jsonPath("$.request.groupId").value(nullValue()));
    }

    @Test
    void profileWithoutLoginIs401() throws Exception {
        String body = json(eveningInWrzeszcz(Map.of("profileIds", List.of(ania.profileId()))));
        mvc.perform(post("/api/plans").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
        // wygasły / zły token na publicznym endpoincie jest ignorowany - i tak 401 z powodu profileIds
        mvc.perform(post("/api/plans").header("Authorization", "Bearer zly.token.xyz")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void familyWithChildAndStroller() throws Exception {
        perform(post("/api/plans"), ania, eveningInWrzeszcz(Map.of("groupId", group)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.needs", hasItem("stroller")))
                .andExpect(jsonPath("$.request.needs", not(hasItem("family"))))
                .andExpect(jsonPath("$.request.audience").value("dzieci"))
                .andExpect(jsonPath("$.request.groupId").value(group.toString()))
                .andExpect(jsonPath("$.personalizedFor", contains("Ania", "Zosia")))
                // koncert ma stepFree = false w źródle -> wykluczony dla wózka
                .andExpect(jsonPath("$.items[?(@.type == 'event')].eventId", not(hasItem("mock-007"))));
    }

    @Test
    void adjustKeepsProfile() throws Exception {
        Map<String, Object> request = eveningInWrzeszcz(Map.of("profileIds", List.of(ania.profileId())));
        perform(post("/api/plans/adjust"), ania, Map.of("request", request, "command", "bliżej"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.needs", hasItem("stroller")))
                .andExpect(jsonPath("$.request.profileIds", contains(ania.profileId().toString())))
                .andExpect(jsonPath("$.personalizedFor", contains("Ania")));
    }

    @Test
    void profileBudgetAppliesWhenRequestHasNone() throws Exception {
        User kuba = register("Kuba");
        updateProfile(kuba, Map.of("displayName", "Kuba", "maxBudget", 0)).andExpect(status().isOk());
        Map<String, Object> body = eveningInWrzeszcz(Map.of("profileIds", List.of(kuba.profileId())));
        body.remove("budget");

        perform(post("/api/plans"), kuba, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.budget").value(0));
    }

    @Test
    void someoneElsesProfileIs404() throws Exception {
        User stranger = register("Obcy");
        perform(post("/api/plans"), stranger, eveningInWrzeszcz(Map.of("profileIds", List.of(daughter))))
                .andExpect(status().isNotFound());
        perform(post("/api/plans"), stranger, eveningInWrzeszcz(Map.of("groupId", group)))
                .andExpect(status().isNotFound());
    }
}
