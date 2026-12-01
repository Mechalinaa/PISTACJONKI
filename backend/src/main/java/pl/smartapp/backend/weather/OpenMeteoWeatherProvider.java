package pl.smartapp.backend.weather;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Prognoza z Open-Meteo (https://open-meteo.com) - darmowe API bez klucza.
 *
 * Jedno zapytanie zwraca prognozę godzinową na najbliższe {@value #FORECAST_DAYS} dni dla środka Gdańska.
 * Wynik trzymamy w pamięci 30 min (prognoza i tak zmienia się rzadziej), więc planner nie woła API przy każdym planie.
 * Awaria (timeout 2 s, błąd HTTP, zły JSON) = pusta prognoza i plan bez pogody; porażkę pamiętamy 2 min,
 * żeby przy niedziałającym API każdy plan nie czekał na timeout.
 */
@Slf4j
public class OpenMeteoWeatherProvider implements WeatherProvider {

    static final double GDANSK_LAT = 54.35;
    static final double GDANSK_LNG = 18.65;
    static final int FORECAST_DAYS = 7;
    static final String PATH = "/v1/forecast?latitude=" + GDANSK_LAT + "&longitude=" + GDANSK_LNG
            + "&hourly=precipitation_probability,precipitation,temperature_2m"
            + "&timezone=Europe%2FWarsaw&forecast_days=" + FORECAST_DAYS;
    static final Duration CACHE_TTL = Duration.ofMinutes(30);
    static final Duration FAILURE_TTL = Duration.ofMinutes(2);

    /** Odpowiedź Open-Meteo: tablice równoległe do "time" (czas lokalny bez strefy, np. 2026-12-01T13:00). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(Hourly hourly) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Hourly(
            List<String> time,
            @JsonProperty("precipitation_probability") List<Integer> precipitationProbability,
            List<Double> precipitation,
            @JsonProperty("temperature_2m") List<Double> temperature
    ) {
    }

    private record Cached(Instant fetchedAt, List<HourlyWeather> hours) {
        boolean failed() {
            return hours == null;
        }
    }

    private final RestClient restClient;
    private final String sourceUrl;
    private final Clock clock;
    private volatile Cached cached;

    /** Przyjmuje builder, żeby test mógł podpiąć MockRestServiceServer. */
    public OpenMeteoWeatherProvider(RestClient.Builder builder, String baseUrl, Clock clock) {
        this.restClient = builder.build();
        this.sourceUrl = trimSlash(baseUrl) + PATH;
        this.clock = clock;
    }

    @Override
    public Optional<Forecast> forecast(LocalDateTime from, LocalDateTime to) {
        List<HourlyWeather> all = hours();
        if (all == null) {
            return Optional.empty();
        }
        // Godzina 13:00 obejmuje 13:00-14:00, więc liczymy ją dla okna od 13:30.
        LocalDateTime firstHour = from.withMinute(0).withSecond(0).withNano(0);
        List<HourlyWeather> inWindow = all.stream()
                .filter(h -> !h.time().isBefore(firstHour) && h.time().isBefore(to))
                .toList();
        return inWindow.isEmpty() ? Optional.empty() : Optional.of(new Forecast(inWindow, sourceUrl));
    }

    /** Godziny z pamięci albo świeżo pobrane; null = API nie działa. */
    private synchronized List<HourlyWeather> hours() {
        Instant now = clock.instant();
        Cached current = cached;
        if (current != null) {
            Duration ttl = current.failed() ? FAILURE_TTL : CACHE_TTL;
            if (current.fetchedAt().plus(ttl).isAfter(now)) {
                return current.hours();
            }
        }
        List<HourlyWeather> fresh = fetch();
        cached = new Cached(now, fresh);
        return fresh;
    }

    private List<HourlyWeather> fetch() {
        try {
            Response response = restClient.get().uri(URI.create(sourceUrl)) // URI, nie szablon - "%2F" nie zostanie zakodowane drugi raz
                    .retrieve().body(Response.class);
            if (response == null || response.hourly() == null || response.hourly().time() == null) {
                log.warn("Open-Meteo zwrócił odpowiedź bez prognozy godzinowej");
                return null;
            }
            return toHours(response.hourly());
        } catch (RestClientException | DateTimeParseException e) { // timeout, błąd HTTP, zły JSON
            log.warn("Prognoza Open-Meteo niedostępna: {}", e.getMessage());
            return null;
        }
    }

    static List<HourlyWeather> toHours(Hourly hourly) {
        List<HourlyWeather> result = new ArrayList<>();
        for (int i = 0; i < hourly.time().size(); i++) {
            result.add(new HourlyWeather(
                    LocalDateTime.parse(hourly.time().get(i)),
                    at(hourly.precipitationProbability(), i),
                    at(hourly.precipitation(), i),
                    at(hourly.temperature(), i)));
        }
        return List.copyOf(result);
    }

    /** Brak tablicy albo krótsza tablica = źródło nie podaje -> null (nie 0). */
    private static <T> T at(List<T> values, int index) {
        return values == null || index >= values.size() ? null : values.get(index);
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
