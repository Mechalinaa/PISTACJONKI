package pl.smartapp.backend.weather;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Źródło prognozy pogody. Implementacje: {@link OpenMeteoWeatherProvider} (HTTP) i wyłączona
 * ({@link WeatherConfig}); w testach stub.
 *
 * Pusta odpowiedź = brak prognozy (wyłączona, awaria, dzień poza zakresem prognozy).
 * Planner liczy wtedy plan bez pogody (weather: null), a nie zgaduje.
 */
public interface WeatherProvider {

    /** Godziny w [from, to) czasu lokalnego Europe/Warsaw. */
    Optional<Forecast> forecast(LocalDateTime from, LocalDateTime to);
}
