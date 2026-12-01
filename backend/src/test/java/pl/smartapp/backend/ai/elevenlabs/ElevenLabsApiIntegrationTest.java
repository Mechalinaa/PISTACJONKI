package pl.smartapp.backend.ai.elevenlabs;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.support.ApiTestSupport;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoint przez całą ścieżkę HTTP + Spring Security, z podmienionym klientem ElevenLabs
 * (@MockitoBean - w Spring Boot 4 zastępuje usunięte @MockBean).
 */
class ElevenLabsApiIntegrationTest extends ApiTestSupport {

    private static final String URL = "/api/elevenlabs/signed-url";

    @MockitoBean
    ElevenLabsClient client;

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verify(client, never()).getSignedUrl();
    }

    @Test
    void returnsSignedUrlForLoggedInUserWithoutCaching() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");

        perform(get(URL), register("Ola"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedUrl").value("wss://example.test/abc"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void elevenLabsErrorBecomesProblemDetail() throws Exception {
        when(client.getSignedUrl()).thenThrow(ApiException.of(HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR",
                "Nie udało się rozpocząć rozmowy z agentem głosowym."));

        perform(get(URL), register("Ola"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.code").value("VOICE_PROVIDER_ERROR"));
    }

    @Test
    void allowsFrontendOrigin() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");

        perform(get(URL).header("Origin", "http://localhost:5173"), register("Ola"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }
}
