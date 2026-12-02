package pl.smartapp.backend.transit;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.smartapp.backend.auth.AgentSessionTokens;
import pl.smartapp.backend.support.ApiTestSupport;
import pl.smartapp.backend.support.StubOtpServer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Komunikacja miejska przez HTTP na prawdziwym PostgreSQL (Testcontainers): ścieżka gościa (publiczne trasy
 * i łańcuch), zalogowanego (dojazdy zapisane w planie dnia jako TRANSIT) i agenta (token rozmowy).
 * OTP zastępuje StubOtpServer (test-only); format odpowiedzi prawdziwego OTP sprawdza TransitLiveOtpTest.
 * Dane dev (mock_events.json), sobota 5.12.2026: mock-014 11:00–12:00, mock-016 16:00–18:00.
 */
class TransitApiIntegrationTest extends ApiTestSupport {

    private static final String DATE = "2026-12-05";
    private static final StubOtpServer OTP = new StubOtpServer();

    @DynamicPropertySource
    static void otp(DynamicPropertyRegistry registry) {
        registry.add("app.transit.otp-url", OTP::url);
        registry.add("app.transit.geocoder-url", () -> ""); // bez sieci: adresy jako dzielnice / współrzędne
    }

    @AfterAll
    static void stopOtp() {
        OTP.stop();
    }

    @AfterEach
    void otpUp() {
        OTP.down.set(false);
    }

    @Autowired
    AgentSessionTokens agentSessions;

    @Test
    void statusReportsServiceRange() throws Exception {
        mvc.perform(get("/api/transit/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.serviceStart", startsWith("2026-12-")));
    }

    @Test
    void guestRouteFromDistrictToEventArrivesBeforeStart() throws Exception {
        mvc.perform(post("/api/transit/routes").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("from", Map.of("address", "Wrzeszcz"), "to", Map.of("eventId", "mock-016"),
                                "arriveBy", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from.label").value("Wrzeszcz"))
                .andExpect(jsonPath("$.arriveBy").value(true))
                .andExpect(jsonPath("$.time").value("2026-12-05T15:55:00+01:00"))
                .andExpect(jsonPath("$.itineraries[0].arrival").value("2026-12-05T15:55:00+01:00"))
                .andExpect(jsonPath("$.itineraries[0].summary").value("Tramwaj 8"))
                .andExpect(jsonPath("$.itineraries[0].legs", hasSize(3)))
                .andExpect(jsonPath("$.itineraries[0].legs[0].mode").value("WALK"))
                .andExpect(jsonPath("$.itineraries[0].walkMin").value(10));
    }

    @Test
    void guestChainUsesGeolocationAndEventIds() throws Exception {
        mvc.perform(post("/api/transit/chain").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("origin", Map.of("lat", 54.38, "lon", 18.60), "date", DATE,
                                "eventIds", List.of("mock-016", "mock-014")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origin.label").value("Twoja lokalizacja"))
                .andExpect(jsonPath("$.allOnTime").value(true))
                .andExpect(jsonPath("$.legs[0].eventId").value("mock-014")) // posortowane po godzinie
                .andExpect(jsonPath("$.legs[0].status").value("OK"))
                .andExpect(jsonPath("$.legs[1].status").value("OK"))
                .andExpect(jsonPath("$.legs[1].slackMin").value(210)); // 12:00 koniec -> odjazd 15:30
    }

    @Test
    void unknownAddressAndOutsideAreaAreClientErrors() throws Exception {
        mvc.perform(post("/api/transit/routes").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("from", Map.of("address", "Nieistniejąca 999"), "to", Map.of("eventId", "mock-016")))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"));
        mvc.perform(post("/api/transit/routes").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("from", Map.of("lat", 52.23, "lon", 21.01), "to", Map.of("eventId", "mock-016")))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("OUTSIDE_AREA"));
    }

    @Test
    void otpDownIs503WithCode() throws Exception {
        OTP.down.set(true);
        mvc.perform(post("/api/transit/routes").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("from", Map.of("address", "Wrzeszcz"), "to", Map.of("eventId", "mock-016")))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("TRANSIT_UNAVAILABLE"));
        mvc.perform(get("/api/transit/status"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void loggedInPlanGetsTransitItemsAndCanClearThem() throws Exception {
        User ania = register("Ania");
        String planId = planWithTwoEvents(ania);

        String body = perform(post("/api/day-plans/" + planId + "/transit"), ania,
                Map.of("origin", Map.of("address", "Wrzeszcz"), "bufferMinutes", 5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedLegs").value(2))
                .andExpect(jsonPath("$.chain.allOnTime").value(true))
                .andExpect(jsonPath("$.plan.items", hasSize(4)))
                .andExpect(jsonPath("$.plan.items[0].type").value("TRANSIT"))
                .andExpect(jsonPath("$.plan.items[0].startTime").value("10:30:00"))
                .andExpect(jsonPath("$.plan.items[0].endTime").value("10:55:00"))
                .andExpect(jsonPath("$.plan.items[0].title").value("Dojazd: Tramwaj 8"))
                .andExpect(jsonPath("$.plan.items[0].travelTimeMinutes").value(25))
                .andExpect(jsonPath("$.plan.items[1].eventId").value("mock-014"))
                .andExpect(jsonPath("$.plan.items[2].type").value("TRANSIT"))
                .andExpect(jsonPath("$.plan.items[3].eventId").value("mock-016"))
                .andReturn().getResponse().getContentAsString();
        String route = JsonPath.read(body, "$.plan.items[0].route");
        assertThat(route).contains("\"itinerary\"").contains("\"TRAM\"");

        // trasa jest zapisana w bazie (plan odczytany ponownie)
        perform(get("/api/day-plans/" + planId), ania)
                .andExpect(jsonPath("$.items[0].route", containsString("Przystanek A")))
                .andExpect(jsonPath("$.startTime").value("09:00:00")); // okno planu nie kurczy się

        // ponowne włączenie zastępuje dojazdy, nie dubluje ich
        perform(post("/api/day-plans/" + planId + "/transit"), ania, Map.of("origin", Map.of("lat", 54.38, "lon", 18.60)))
                .andExpect(jsonPath("$.plan.items", hasSize(4)));

        perform(delete("/api/day-plans/" + planId + "/transit"), ania)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].type").value("EVENT"));
    }

    @Test
    void planTransitRequiresLoginAndOwnPlan() throws Exception {
        User ania = register("Ania");
        User obcy = register("Obcy");
        String planId = planWithTwoEvents(ania);
        mvc.perform(post("/api/day-plans/" + planId + "/transit").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("origin", Map.of("address", "Wrzeszcz")))))
                .andExpect(status().isUnauthorized());
        perform(post("/api/day-plans/" + planId + "/transit"), obcy, Map.of("origin", Map.of("address", "Wrzeszcz")))
                .andExpect(status().isNotFound());
    }

    @Test
    void agentAddsTransitToLoggedInPlanWithConversationToken() throws Exception {
        User ania = register("Ania");
        planWithTwoEvents(ania);
        String token = agentSessions.issue(ania.id());

        mvc.perform(post("/api/agent/day-plans/transit").header("X-Agent-Session", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("date", DATE, "origin", "Wrzeszcz"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.message", startsWith("Dodano do planu dojazdów: 2.")))
                .andExpect(jsonPath("$.message", containsString("Wyjdź o 10:30")))
                .andExpect(jsonPath("$.plan.items", hasSize(4)));

        // bez tokenu rozmowy (gość) nic nie zapisujemy
        mvc.perform(post("/api/agent/day-plans/transit").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("date", DATE, "origin", "Wrzeszcz"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void agentRouteToolIsPublicAndSpoken() throws Exception {
        mvc.perform(post("/api/agent/transit/route").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("from", "Oliwa", "to_event_id", "mock-016"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.message", startsWith("Trasa z Oliwa do")))
                .andExpect(jsonPath("$.message", containsString("Tramwaj 8 o 15:35")))
                .andExpect(jsonPath("$.message", containsString("Na miejscu o 15:55")));
        mvc.perform(post("/api/agent/transit/route").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.message", startsWith("Zapytaj rozmówcę")));
    }

    /** Plan zalogowanego z dwoma wydarzeniami (szkic z agenta, potem edycja jak w UI). */
    private String planWithTwoEvents(User user) throws Exception {
        String token = agentSessions.issue(user.id());
        String generated = mvc.perform(post("/api/agent/day-plans/generate").header("X-Agent-Session", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("date", DATE, "fromHour", "9", "toHour", "21"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String planId = JsonPath.read(generated, "$.planId");
        perform(put("/api/day-plans/" + planId), user, Map.of("items", List.of(
                Map.of("type", "EVENT", "eventId", "mock-014", "title", "Teatrzyk", "startTime", "11:00", "endTime", "12:00"),
                Map.of("type", "EVENT", "eventId", "mock-016", "title", "Jarmark", "startTime", "16:00", "endTime", "18:00"))))
                .andExpect(status().isOk());
        return planId;
    }
}
