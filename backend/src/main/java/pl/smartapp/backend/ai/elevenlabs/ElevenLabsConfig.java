package pl.smartapp.backend.ai.elevenlabs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Składa klienta ElevenLabs z konfiguracji (app.elevenlabs.* w application.properties, sekrety z .env).
 *
 * RestClient budujemy sami: w Spring Boot 4 automatycznie konfigurowany RestClient.Builder
 * jest w osobnym starterze, a do jednego wywołania nie potrzebujemy dodatkowej zależności.
 * Timeouty są krótkie: frontend czeka na odpowiedź, zanim zacznie rozmowę.
 */
@Configuration
class ElevenLabsConfig {

    @Bean
    ElevenLabsClient elevenLabsClient(@Value("${app.elevenlabs.base-url}") String baseUrl,
                                      @Value("${app.elevenlabs.api-key:}") String apiKey,
                                      @Value("${app.elevenlabs.agent-id:}") String agentId,
                                      @Value("${app.elevenlabs.connect-timeout}") Duration connectTimeout,
                                      @Value("${app.elevenlabs.read-timeout}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory);
        return new ElevenLabsClient(builder, apiKey, agentId);
    }
}
