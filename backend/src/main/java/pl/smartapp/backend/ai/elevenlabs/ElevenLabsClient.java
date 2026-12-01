package pl.smartapp.backend.ai.elevenlabs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import pl.smartapp.backend.common.error.ApiException;

/**
 * Jedyne miejsce w backendzie, które rozmawia z ElevenLabs i zna klucz API.
 *
 * Agent ma włączone uwierzytelnianie, więc przeglądarka nie może połączyć się z nim po samym agent_id.
 * Backend (z kluczem) prosi ElevenLabs o jednorazowy, krótko ważny adres wss://, a frontend
 * łączy się już tym adresem - klucz nigdy nie trafia do przeglądarki.
 *
 * Błędy ElevenLabs tłumaczymy na nasze statusy (ProblemDetail z polem "code").
 * Frontend nie dostaje treści odpowiedzi ElevenLabs - ta trafia tylko do logów.
 * Ani klucza, ani wydanego signed URL (to też poświadczenie) nie logujemy.
 */
@Slf4j
class ElevenLabsClient {

    static final String SIGNED_URL_PATH = "/v1/convai/conversation/get-signed-url";
    private static final int MAX_LOGGED_BODY = 300;

    private final RestClient restClient;
    private final String apiKey;
    private final String agentId;

    /** Przyjmuje builder (a nie gotowy RestClient), żeby test mógł podpiąć MockRestServiceServer. */
    ElevenLabsClient(RestClient.Builder builder, String apiKey, String agentId) {
        this.restClient = builder.build();
        this.apiKey = apiKey;
        this.agentId = agentId;
    }

    /** Odpowiedź ElevenLabs: {"signed_url": "wss://..."}. Nieznane pola (np. conversation_id) ignorujemy. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record SignedUrlResponse(@JsonProperty("signed_url") String signedUrl) {
    }

    String getSignedUrl() {
        if (isBlank(apiKey) || isBlank(agentId)) {
            throw ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_NOT_CONFIGURED",
                    "Agent głosowy nie jest skonfigurowany na serwerze.");
        }

        SignedUrlResponse response;
        try {
            response = restClient.get()
                    .uri(uri -> uri.path(SIGNED_URL_PATH).queryParam("agent_id", agentId).build())
                    .header("xi-api-key", apiKey)
                    .retrieve() // 4xx/5xx -> RestClientResponseException
                    .body(SignedUrlResponse.class);
        } catch (RestClientResponseException e) {
            throw fromErrorResponse(e);
        } catch (ResourceAccessException e) { // timeout albo brak połączenia
            log.warn("ElevenLabs nie odpowiedział: {}", e.getMessage());
            throw ApiException.of(HttpStatus.GATEWAY_TIMEOUT, "VOICE_PROVIDER_TIMEOUT",
                    "Usługa głosowa nie odpowiada. Spróbuj ponownie za chwilę.");
        } catch (RestClientException e) { // np. odpowiedź, której nie da się odczytać jako JSON
            log.warn("Nieprawidłowa odpowiedź ElevenLabs: {}", e.getMessage());
            throw upstreamError();
        }

        if (response == null || isBlank(response.signedUrl())) {
            log.warn("ElevenLabs zwrócił odpowiedź bez signed_url");
            throw upstreamError();
        }
        return response.signedUrl();
    }

    private static ApiException fromErrorResponse(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        log.warn("ElevenLabs odpowiedział statusem {}: {}", status, truncate(e.getResponseBodyAsString()));
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_PROVIDER_BUSY",
                    "Usługa głosowa jest chwilowo przeciążona. Spróbuj ponownie za chwilę.");
        }
        // 401/403 (zły klucz), 404/422 (złe id agenta), 5xx - wina serwisu albo naszej konfiguracji, nie użytkownika.
        return upstreamError();
    }

    private static ApiException upstreamError() {
        return ApiException.of(HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_ERROR",
                "Nie udało się rozpocząć rozmowy z agentem głosowym.");
    }

    private static String truncate(String body) {
        return body.length() <= MAX_LOGGED_BODY ? body : body.substring(0, MAX_LOGGED_BODY) + "...";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
