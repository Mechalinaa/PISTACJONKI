package pl.smartapp.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rejestracja, logowanie (email + Google z fałszywym dekoderem) i ochrona endpointów. */
class AuthIntegrationTest extends ApiTestSupport {

    private static final String PASSWORD = "tajne-haslo-123";

    @Test
    void registerThenLoginThenMe() throws Exception {
        String email = randomEmail();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "  " + email.toUpperCase() + " ", "password", PASSWORD,
                                "displayName", "Krystyna"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.me.email").value(email)) // znormalizowany: trim + lower-case
                .andExpect(jsonPath("$.me.profile.kind").value("SELF"))
                .andExpect(jsonPath("$.me.profile.displayName").value("Krystyna"));

        String token = read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()), "$.token");

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.hasPassword").value(true))
                .andExpect(jsonPath("$.googleLinked").value(false))
                .andExpect(jsonPath("$.healthDataConsent").value(false))
                .andExpect(jsonPath("$.profile.labels").isEmpty())
                .andExpect(jsonPath("$.profile.needsVisibleToGroups").value(false));
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
        User user = register("Kuba");
        String wrongPassword = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", user.email(), "password", "zle-haslo-123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", randomEmail(), "password", "zle-haslo-123"))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        // identyczna treść = nie da się odróżnić, czy konto istnieje
        assertThat(unknownEmail).isEqualTo(wrongPassword);
    }

    @Test
    void duplicateEmailIsRejected() throws Exception {
        User user = register("Olena");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", user.email().toUpperCase(), "password", PASSWORD,
                                "displayName", "Ktoś inny"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    @Test
    void registerValidatesInput() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "nie-email", "password", "krotkie", "displayName", ""))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(3));
    }

    @Test
    void googleCreatesAccountThenLogsInAgain() throws Exception {
        String sub = "google-" + UUID.randomUUID();
        String email = randomEmail();
        String firstId = read(mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("idToken", fakeGoogle.issue(sub, email, true, "Anna Nowak")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.me.email").value(email))
                .andExpect(jsonPath("$.me.hasPassword").value(false))
                .andExpect(jsonPath("$.me.googleLinked").value(true))
                .andExpect(jsonPath("$.me.profile.displayName").value("Anna Nowak")), "$.me.id");

        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("idToken", fakeGoogle.issue(sub, email, true, "Anna Nowak")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.me.id").value(firstId));

        // konto bez hasła nie daje się zalogować hasłem - ten sam błąd co zawsze
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @Test
    void googleLinksExistingAccountWithVerifiedEmail() throws Exception {
        User user = register("Jan");
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("idToken",
                                fakeGoogle.issue("google-" + UUID.randomUUID(), user.email(), true, "Jan K.")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.me.id").value(user.id().toString()))
                .andExpect(jsonPath("$.me.googleLinked").value(true))
                // hasło ustawione przy niezweryfikowanym emailu jest unieważniane (ochrona przed przejęciem konta)
                .andExpect(jsonPath("$.me.hasPassword").value(false))
                // nazwa z profilu zostaje - Google jej nie nadpisuje
                .andExpect(jsonPath("$.me.profile.displayName").value("Jan"));
    }

    @Test
    void googleRejectsUnverifiedEmailAndBadToken() throws Exception {
        User user = register("Ewa");
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("idToken",
                                fakeGoogle.issue("google-" + UUID.randomUUID(), user.email(), false, "Ewa")))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GOOGLE_EMAIL_NOT_VERIFIED"));
        // konto nie zostało połączone
        perform(get("/api/me"), user).andExpect(jsonPath("$.googleLinked").value(false));

        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("idToken", "podrobiony-token"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_GOOGLE_TOKEN"));
    }

    @Test
    void publicEndpointsWorkWithoutTokenAndPrivateOnesNeedIt() throws Exception {
        mvc.perform(get("/api/events")).andExpect(status().isOk());
        mvc.perform(get("/api/labels")).andExpect(status().isOk());

        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/groups")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/profiles/combined").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", "Bearer nie.jest.tokenem"))
                .andExpect(status().isUnauthorized());
        // JWT użytkownika nie otwiera admina (osobny łańcuch, tylko X-Import-Token); bez IMPORT_TOKEN import jest wyłączony
        perform(post("/api/admin/events/import"), register("Admin?")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void tokenOfDeletedAccountStopsWorking() throws Exception {
        User user = register("Do usunięcia");
        perform(delete("/api/me"), user).andExpect(status().isNoContent());
        perform(get("/api/me"), user)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code", equalTo("ACCOUNT_NOT_FOUND")));
    }
}
