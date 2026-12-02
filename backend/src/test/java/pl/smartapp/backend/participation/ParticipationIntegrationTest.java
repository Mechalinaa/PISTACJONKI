package pl.smartapp.backend.participation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pl.smartapp.backend.auth.AgentSessionTokens;
import pl.smartapp.backend.support.ApiTestSupport;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** „Wybieram się” i „Mój dzień”: zapis w bazie, brak duplikatów, rozdzielenie użytkowników, agent (token rozmowy). */
class ParticipationIntegrationTest extends ApiTestSupport {

    @Autowired
    AgentSessionTokens agentSessions;

    @Test
    void addRemoveAndListSortedByDateAndTime() throws Exception {
        User ania = register("Ania");
        // celowo nie po kolei: sobota 16:00, wtorek 19:00, sobota 11:00, wtorek 12:30
        for (String id : new String[]{"mock-016", "mock-003", "mock-014", "mock-001"}) {
            perform(post("/api/events/" + id + "/participation"), ania)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.going").value(true))
                    .andExpect(jsonPath("$.changed").value(true));
        }
        perform(get("/api/events/my-day"), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mock-001", "mock-003", "mock-014", "mock-016")));

        perform(delete("/api/events/mock-003/participation"), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.going").value(false))
                .andExpect(jsonPath("$.changed").value(true));
        perform(get("/api/events/my-day"), ania)
                .andExpect(jsonPath("$[*].id", contains("mock-001", "mock-014", "mock-016")));

        // ponowne usunięcie nie jest błędem
        perform(delete("/api/events/mock-003/participation"), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false));
    }

    @Test
    void addingTwiceDoesNotDuplicate() throws Exception {
        User ania = register("Ania");
        perform(post("/api/events/mock-005/participation"), ania).andExpect(jsonPath("$.changed").value(true));
        perform(post("/api/events/mock-005/participation"), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.message").value("„Popołudnie przy kawie i grach planszowych” już jest w zakładce Mój dzień."));
        perform(get("/api/events/my-day"), ania).andExpect(jsonPath("$", hasSize(1)));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM user_event_participations WHERE user_id = ?", Integer.class, ania.id())).isEqualTo(1);
    }

    @Test
    void listsAreSeparatedBetweenUsers() throws Exception {
        User ania = register("Ania");
        User bartek = register("Bartek");
        perform(post("/api/events/mock-007/participation"), ania).andExpect(status().isOk());
        perform(post("/api/events/mock-011/participation"), bartek).andExpect(status().isOk());

        perform(get("/api/events/my-day"), ania).andExpect(jsonPath("$[*].id", contains("mock-007")));
        perform(get("/api/events/my-day"), bartek).andExpect(jsonPath("$[*].id", contains("mock-011")));

        // Bartek „usuwa” wydarzenie Ani – usuwa tylko ze swojej (pustej) listy
        perform(delete("/api/events/mock-007/participation"), bartek).andExpect(jsonPath("$.changed").value(false));
        perform(get("/api/events/my-day"), ania).andExpect(jsonPath("$[*].id", contains("mock-007")));
    }

    @Test
    void unknownEventIs404AndAnonymousIs401() throws Exception {
        User ania = register("Ania");
        perform(post("/api/events/nie-ma-takiego/participation"), ania).andExpect(status().isNotFound());
        mvc.perform(post("/api/events/mock-001/participation")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/events/my-day")).andExpect(status().isUnauthorized());
        // publiczne GET /api/events/{id} dalej działa bez logowania
        mvc.perform(get("/api/events/mock-001")).andExpect(status().isOk());
    }

    @Test
    void agentUsesTheSameEndpointsWithConversationToken() throws Exception {
        User ania = register("Ania");
        String token = agentSessions.issue(ania.id());

        mvc.perform(post("/api/events/mock-012/participation").header("X-Agent-Session", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Dodano „City walk in English – Gdańsk Old Town” do zakładki Mój dzień."));
        // frontend (JWT) widzi zmianę zrobioną przez agenta - jedno źródło prawdy
        perform(get("/api/events/my-day"), ania).andExpect(jsonPath("$[*].id", contains("mock-012")));

        mvc.perform(delete("/api/events/mock-012/participation").header("X-Agent-Session", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true));
        perform(get("/api/events/my-day"), ania).andExpect(jsonPath("$", empty()));
    }

    @Test
    void invalidConversationTokenIsRejectedAndDoesNotOpenAccount() throws Exception {
        User ania = register("Ania");
        mvc.perform(post("/api/events/mock-001/participation").header("X-Agent-Session", "zmyslony-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AGENT_SESSION_REQUIRED"));

        // token rozmowy nie działa na koncie i profilach
        String token = agentSessions.issue(ania.id());
        mvc.perform(get("/api/me").header("X-Agent-Session", token)).andExpect(status().isUnauthorized());
    }
}
