package pl.smartapp.backend.weather;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * Pogoda dla plannera (app.weather.* w application.properties).
 * app.weather.enabled=false -> provider zawsze bez prognozy (plan liczony bez pogody, weather: null).
 * Timeout 2 s na połączenie i odczyt: plan ma wrócić szybko także wtedy, gdy Open-Meteo nie odpowiada.
 */
@Configuration
class WeatherConfig {

    static final Duration TIMEOUT = Duration.ofSeconds(2);

    @Bean
    WeatherProvider weatherProvider(@Value("${app.weather.enabled:true}") boolean enabled,
                                    @Value("${app.weather.base-url:https://api.open-meteo.com}") String baseUrl,
                                    Clock clock) {
        if (!enabled) {
            return (from, to) -> Optional.empty();
        }
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(TIMEOUT);
        return new OpenMeteoWeatherProvider(RestClient.builder().requestFactory(requestFactory), baseUrl, clock);
    }
}
