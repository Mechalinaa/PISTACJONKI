package pl.smartapp.backend.transit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

/**
 * Komunikacja miejska (app.transit.* w application.properties):
 *  - OpenTripPlanner 2 (GTFS ZTM Gdańsk + OSM Trójmiasta) z transit/compose.yaml, adres OTP_URL;
 *  - geokodowanie adresów: Nominatim (OSM), tylko Trójmiasto. Pusty adres geokodera = tylko dzielnice,
 *    współrzędne (geolokalizacja) i miejsca wydarzeń.
 */
@Configuration
class TransitConfig {

    @Bean
    OtpClient otpClient(@Value("${app.transit.otp-url:}") String otpUrl,
                        @Value("${app.transit.timeout:15s}") Duration timeout) {
        return new OtpClient(RestClient.builder().requestFactory(factory(timeout)), otpUrl);
    }

    @Bean
    Geocoder geocoder(@Value("${app.transit.geocoder-url:}") String geocoderUrl,
                      @Value("${app.transit.geocoder-user-agent:GdanskSieDzieje/1.0}") String userAgent) {
        if (geocoderUrl.isBlank()) {
            return query -> Optional.empty();
        }
        return new NominatimGeocoder(RestClient.builder().requestFactory(factory(Duration.ofSeconds(5))), geocoderUrl,
                userAgent);
    }

    private static JdkClientHttpRequestFactory factory(Duration timeout) {
        // HTTP/1.1: serwer OTP (Grizzly) zawiesza się na próbie upgrade do h2c, którą JDK HttpClient robi domyślnie.
        HttpClient httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        return requestFactory;
    }
}
