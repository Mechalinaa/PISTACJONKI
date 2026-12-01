package pl.smartapp.backend.ai.elevenlabs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pl.smartapp.backend.common.error.ApiException;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Test jednostkowy klienta bez prawdziwego ElevenLabs: MockRestServiceServer podmienia warstwę HTTP
 * RestClienta, sprawdza wysłane żądanie i zwraca przygotowaną odpowiedź.
 */
class ElevenLabsClientTest {

    private static final String BASE_URL = "https://api.elevenlabs.io";
    private static final String EXPECTED_URL = BASE_URL + ElevenLabsClient.SIGNED_URL_PATH + "?agent_id=agent_123";

    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
    }

    private ElevenLabsClient client(String apiKey, String agentId) {
        return new ElevenLabsClient(builder, apiKey, agentId);
    }

    @Test
    void sendsApiKeyAndAgentIdAndReturnsSignedUrl() {
        server.expect(requestTo(EXPECTED_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("xi-api-key", "test-key"))
                .andRespond(withSuccess("{\"signed_url\":\"wss://example.test/abc\",\"conversation_id\":\"c1\"}",
                        MediaType.APPLICATION_JSON));

        String signedUrl = client("test-key", "agent_123").getSignedUrl();

        assertThat(signedUrl).isEqualTo("wss://example.test/abc");
        server.verify();
    }

    @Test
    void missingConfigurationGives503WithoutCallingElevenLabs() {
        ElevenLabsClient client = client("", "agent_123"); // server bez oczekiwań = żadne żądanie nie może wyjść

        assertApiError(client, HttpStatus.SERVICE_UNAVAILABLE, "VOICE_NOT_CONFIGURED");
        server.verify();
    }

    @Test
    void invalidApiKeyGives502() {
        server.expect(requestTo(EXPECTED_URL))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .body("{\"detail\":{\"status\":\"invalid_api_key\"}}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertApiError(client("bad-key", "agent_123"), HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR");
    }

    @Test
    void invalidAgentIdGives502() {
        server.expect(requestTo(EXPECTED_URL)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT));

        assertApiError(client("test-key", "agent_123"), HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR");
    }

    @Test
    void rateLimitGives503() {
        server.expect(requestTo(EXPECTED_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertApiError(client("test-key", "agent_123"), HttpStatus.SERVICE_UNAVAILABLE, "VOICE_PROVIDER_BUSY");
    }

    @Test
    void timeoutGives504() {
        server.expect(requestTo(EXPECTED_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertApiError(client("test-key", "agent_123"), HttpStatus.GATEWAY_TIMEOUT, "VOICE_PROVIDER_TIMEOUT");
    }

    @Test
    void responseWithoutSignedUrlGives502() {
        server.expect(requestTo(EXPECTED_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertApiError(client("test-key", "agent_123"), HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR");
    }

    private static void assertApiError(ElevenLabsClient client, HttpStatus status, String code) {
        assertThatThrownBy(client::getSignedUrl)
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(status);
                    assertThat(e.getBody().getProperties()).containsEntry("code", code);
                });
    }
}
