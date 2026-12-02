package pl.smartapp.backend.transit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;

import java.net.http.HttpClient;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test na żywym OpenTripPlannerze z grafem GTFS ZTM Gdańsk (transit/compose.yaml). Domyślnie pomijany.
 * Uruchomienie: OTP_LIVE_URL=http://localhost:8888 ./mvnw test -Dtest=TransitLiveOtpTest
 * Sprawdza, że zapytanie GraphQL i parser pasują do prawdziwego OTP (StubOtpServer naśladuje ten format).
 */
@EnabledIfEnvironmentVariable(named = "OTP_LIVE_URL", matches = "https?://.+")
class TransitLiveOtpTest {

    private final OtpClient client = new OtpClient(RestClient.builder().requestFactory(new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build())), System.getenv("OTP_LIVE_URL"));

    @Test
    void wrzeszczToMainTownByTramArriveBy() {
        var status = client.status();
        assertThat(status.available()).isTrue();
        // jutro 18:00 - w zakresie rozkładu, który ZTM publikuje na kilka dni naprzód
        OffsetDateTime arriveBy = TransitService.at(LocalDate.now(OtpClient.ZONE).plusDays(1), LocalTime.of(18, 0));
        assertThat(arriveBy).isBetween(status.serviceStart(), status.serviceEnd());

        OtpClient.Outcome outcome = client.plan(new TransitPlace("Wrzeszcz", 54.3810, 18.6060),
                new TransitPlace("Długi Targ", 54.3485, 18.6535), arriveBy, true, 3);

        assertThat(outcome.errorCodes()).isEmpty();
        assertThat(outcome.itineraries()).isNotEmpty();
        TransitItinerary withTransit = outcome.itineraries().stream()
                .filter(it -> it.legs().stream().anyMatch(l -> !l.walking())).findFirst().orElseThrow();
        assertThat(withTransit.arrival()).isBeforeOrEqualTo(arriveBy);
        assertThat(withTransit.legs()).anyMatch(l -> l.line() != null && l.geometry() != null && !l.geometry().isBlank());
        assertThat(withTransit.departure().getOffset()).isEqualTo(arriveBy.getOffset()); // Europe/Warsaw
    }
}
