package pl.smartapp.backend.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import pl.smartapp.backend.support.ApiTestSupport;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Pierwsza propozycja bez logowania": wszystko, czego potrzebuje przeglądanie i agent głosowy, jest publiczne,
 * a stary / zepsuty token w przeglądarce tego nie psuje. Konto, profile i grupy zostają za logowaniem.
 * (signed-url anonimowo i limit 429 - ElevenLabsApiIntegrationTest.)
 */
class PublicAccessIntegrationTest extends ApiTestSupport {

    private static final String[] PUBLIC_GETS = {
            "/api/events", "/api/events/mock-001", "/api/labels", "/api/districts",
            "/api/agent/events/search", "/api/agent/events/mock-008", "/actuator/health"};

    private static final String[] PROTECTED_GETS = {
            "/api/me", "/api/groups", "/api/profiles/" + UUID.randomUUID() };

    @Autowired
    JwtEncoder jwtEncoder;

    @Test
    void publicEndpointsWorkWithoutToken() throws Exception {
        for (String url : PUBLIC_GETS) {
            mvc.perform(get(url)).andExpect(status().isOk());
        }
    }

    @Test
    void accountProfilesAndGroupsStillRequireLogin() throws Exception {
        for (String url : PROTECTED_GETS) {
            mvc.perform(get(url))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
    }

    @Test
    void expiredOrBrokenTokenDoesNotBreakPublicBrowsing() throws Exception {
        String expired = token(Instant.now().minus(1, ChronoUnit.HOURS));
        for (String url : PUBLIC_GETS) {
            mvc.perform(get(url).header("Authorization", "Bearer " + expired)).andExpect(status().isOk());
            mvc.perform(get(url).header("Authorization", "Bearer to-nie-jest-jwt")).andExpect(status().isOk());
        }
    }

    @Test
    void expiredTokenOnProtectedEndpointIsStill401() throws Exception {
        String expired = token(Instant.now().minus(1, ChronoUnit.HOURS));
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", "Bearer to-nie-jest-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validTokenStillWorksOnPublicAndProtectedEndpoints() throws Exception {
        User user = register("Krystyna");
        perform(get("/api/events"), user).andExpect(status().isOk());
        perform(get("/api/me"), user).andExpect(status().isOk());
    }

    @Test
    void districtsListContainsAliases() throws Exception {
        mvc.perform(get("/api/districts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(34)))
                .andExpect(jsonPath("$[?(@.id == 'piecki-migowo')].aliases[*]", hasItem("Morena")))
                .andExpect(jsonPath("$[?(@.id == 'zaspa-mlyniec')].aliases[*]", hasItem("Zaspa")));
    }

    @Test
    void agentToolsSpeakHumanAndNeverInventData() throws Exception {
        // mock-008: cena i dostępność = null w danych
        mvc.perform(get("/api/agent/events/mock-008"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value("brak danych o cenie"))
                .andExpect(jsonPath("$.accessibility").value("brak danych o dostępności"))
                .andExpect(jsonPath("$.url").exists());

        mvc.perform(get("/api/agent/events/search").param("district", "Zaspie"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.didYouMean", hasItem("Zaspa")));

        mvc.perform(get("/api/agent/events/search").param("categories", "disco polo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/api/agent/events/nie-ma-takiego"))
                .andExpect(status().isNotFound());
    }

    private String token(Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("smartapp-backend")
                .subject(UUID.randomUUID().toString())
                .issuedAt(expiresAt.minus(24, ChronoUnit.HOURS))
                .expiresAt(expiresAt)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
