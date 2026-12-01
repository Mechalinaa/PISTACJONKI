package pl.smartapp.backend.ai.elevenlabs;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.UUID;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoint przez całą ścieżkę HTTP + Spring Security, z podmienionym klientem ElevenLabs
 * (@MockitoBean - w Spring Boot 4 zastępuje usunięte @MockBean).
 *
 * Limiter liczy żądania per IP przez cały czas życia kontekstu (wspólnego dla testów),
 * więc każdy test używa własnego, losowego adresu IP.
 */
class ElevenLabsApiIntegrationTest extends ApiTestSupport {

    private static final String URL = "/api/elevenlabs/signed-url";

    @MockitoBean
    ElevenLabsClient client;

    @Test
    void worksWithoutLogin() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/anon");

        mvc.perform(fromNewIp(get(URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedUrl").value("wss://example.test/anon"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void returnsSignedUrlForLoggedInUserWithoutCaching() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");

        perform(fromNewIp(get(URL)), register("Ola"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedUrl").value("wss://example.test/abc"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void expiredOrBrokenTokenDoesNotBlockAnonymousUse() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");

        mvc.perform(fromNewIp(get(URL)).header("Authorization", "Bearer zepsuty.token.xyz"))
                .andExpect(status().isOk());
    }

    @Test
    void elevenLabsErrorBecomesProblemDetail() throws Exception {
        when(client.getSignedUrl()).thenThrow(ApiException.of(HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR",
                "Nie udało się rozpocząć rozmowy z agentem głosowym."));

        mvc.perform(fromNewIp(get(URL)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.code").value("VOICE_PROVIDER_ERROR"));
    }

    @Test
    void tooManyRequestsFromOneIpGives429WithRetryAfter() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");
        String ip = randomIp();

        for (int i = 0; i < 10; i++) { // domyślny limit: 10 / godz. na IP
            mvc.perform(fromIp(get(URL), ip)).andExpect(status().isOk());
        }
        mvc.perform(fromIp(get(URL), ip).header("Origin", "http://localhost:5173"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("Access-Control-Expose-Headers",
                        org.hamcrest.Matchers.containsString("Retry-After")))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber());
        verify(client, times(10)).getSignedUrl(); // odrzucone żądanie nie dotarło do ElevenLabs
    }

    /**
     * server.forward-headers-strategy=native: X-Forwarded-For od klienta, który NIE jest zaufanym proxy,
     * jest ignorowany - podrabianie nagłówka nie omija limitu per IP.
     * (Zaufanie do tunelu/proxy z adresów prywatnych realizuje Tomcat RemoteIpValve, którego MockMvc nie uruchamia.)
     */
    @Test
    void spoofedForwardedHeaderDoesNotBypassPerIpLimit() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");
        String client = randomIp();
        for (int i = 0; i < 10; i++) {
            mvc.perform(fromIp(get(URL), client).header("X-Forwarded-For", randomIp()))
                    .andExpect(status().isOk());
        }
        mvc.perform(fromIp(get(URL), client).header("X-Forwarded-For", randomIp()))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void failedElevenLabsCallsDoNotUseUpTheLimit() throws Exception {
        when(client.getSignedUrl()).thenThrow(ApiException.of(HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR",
                "Usługa głosowa chwilowo nie odpowiada."));
        String ip = randomIp();
        for (int i = 0; i < 12; i++) {
            mvc.perform(fromIp(get(URL), ip)).andExpect(status().isBadGateway());
        }
        reset(client);
        when(client.getSignedUrl()).thenReturn("wss://example.test/ok");
        mvc.perform(fromIp(get(URL), ip)).andExpect(status().isOk()); // limit nietknięty przez nieudane próby
    }

    @Test
    void allowsFrontendOrigin() throws Exception {
        when(client.getSignedUrl()).thenReturn("wss://example.test/abc");

        perform(fromNewIp(get(URL)).header("Origin", "http://localhost:5173"), register("Ola"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    private static MockHttpServletRequestBuilder fromNewIp(MockHttpServletRequestBuilder request) {
        return fromIp(request, randomIp());
    }

    private static MockHttpServletRequestBuilder fromIp(MockHttpServletRequestBuilder request, String ip) {
        return request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    /** Losowy adres z puli testowej 10.x.x.x - testy nie dzielą liczników limitera. */
    private static String randomIp() {
        int n = UUID.randomUUID().hashCode() & 0xFFFFFF;
        return "10." + (n >> 16 & 0xFF) + "." + (n >> 8 & 0xFF) + "." + (n & 0xFF);
    }
}
