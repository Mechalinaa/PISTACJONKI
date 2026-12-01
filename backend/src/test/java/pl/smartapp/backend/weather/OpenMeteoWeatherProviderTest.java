package pl.smartapp.backend.weather;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Klient Open-Meteo bez sieci: MockRestServiceServer + zegar, który można przesuwać (cache 30 min). */
class OpenMeteoWeatherProviderTest {

    private static final String BASE_URL = "https://api.open-meteo.com";
    private static final String URL = BASE_URL + OpenMeteoWeatherProvider.PATH;
    private static final String BODY = """
            {"latitude":54.35,"longitude":18.65,"timezone":"Europe/Warsaw",
             "hourly":{"time":["2026-12-05T12:00","2026-12-05T13:00","2026-12-05T14:00"],
                       "precipitation_probability":[40,75,null],
                       "precipitation":[0.0,1.4,0.2],
                       "temperature_2m":[3.1,2.8,2.5]}}
            """;

    private MockRestServiceServer server;
    private RestClient.Builder builder;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new MutableClock(Instant.parse("2026-12-05T10:00:00Z"));
    }

    @Test
    void parsesHourlyForecastAndKeepsNulls() {
        server.expect(requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        OpenMeteoWeatherProvider provider = new OpenMeteoWeatherProvider(builder, BASE_URL, clock);

        Optional<Forecast> forecast = provider.forecast(LocalDateTime.parse("2026-12-05T13:30"), LocalDateTime.parse("2026-12-05T15:00"));

        assertThat(forecast).isPresent();
        assertThat(forecast.get().hours()).extracting(HourlyWeather::time)
                .containsExactly(LocalDateTime.parse("2026-12-05T13:00"), LocalDateTime.parse("2026-12-05T14:00"));
        assertThat(forecast.get().hours().get(1).precipitationProbability()).isNull();
        assertThat(forecast.get().sourceUrl()).isEqualTo(URL).contains("timezone=Europe%2FWarsaw");
        server.verify();
    }

    @Test
    void cachesForThirtyMinutes() {
        server.expect(ExpectedCount.twice(), requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        OpenMeteoWeatherProvider provider = new OpenMeteoWeatherProvider(builder, BASE_URL, clock);
        LocalDateTime from = LocalDateTime.parse("2026-12-05T12:00");
        LocalDateTime to = LocalDateTime.parse("2026-12-05T15:00");

        provider.forecast(from, to);
        clock.advance(Duration.ofMinutes(29));
        provider.forecast(from, to);   // z pamięci
        clock.advance(Duration.ofMinutes(2));
        provider.forecast(from, to);   // po 31 min - nowe zapytanie

        server.verify();
    }

    @Test
    void failureGivesEmptyForecast() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        OpenMeteoWeatherProvider provider = new OpenMeteoWeatherProvider(builder, BASE_URL, clock);

        assertThat(provider.forecast(LocalDateTime.parse("2026-12-05T12:00"), LocalDateTime.parse("2026-12-05T15:00"))).isEmpty();
    }

    @Test
    void timeoutGivesEmptyForecastAndIsRememberedBriefly() {
        server.expect(ExpectedCount.once(), requestTo(URL)).andRespond(withException(new SocketTimeoutException("timeout")));
        OpenMeteoWeatherProvider provider = new OpenMeteoWeatherProvider(builder, BASE_URL, clock);
        LocalDateTime from = LocalDateTime.parse("2026-12-05T12:00");

        assertThat(provider.forecast(from, from.plusHours(3))).isEmpty();
        assertThat(provider.forecast(from, from.plusHours(3))).isEmpty(); // bez drugiego zapytania (2 min pamięci porażki)
        server.verify();
    }

    @Test
    void dayOutsideForecastRangeIsEmpty() {
        server.expect(requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        OpenMeteoWeatherProvider provider = new OpenMeteoWeatherProvider(builder, BASE_URL, clock);

        assertThat(provider.forecast(LocalDateTime.parse("2026-12-20T12:00"), LocalDateTime.parse("2026-12-20T18:00"))).isEmpty();
    }

    /** Zegar testowy z ręcznym przesuwaniem czasu. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
