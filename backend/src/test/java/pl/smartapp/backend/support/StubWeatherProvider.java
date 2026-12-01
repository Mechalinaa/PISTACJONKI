package pl.smartapp.backend.support;

import pl.smartapp.backend.weather.Forecast;
import pl.smartapp.backend.weather.HourlyWeather;
import pl.smartapp.backend.weather.WeatherProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pogoda w testach integracyjnych: domyślnie brak prognozy (plan bez pogody, bez wywołań Open-Meteo).
 * Test może ustawić deszcz na chwilę - pamiętaj o reset() w finally, bo kontekst Springa jest współdzielony.
 */
public class StubWeatherProvider implements WeatherProvider {

    private volatile Integer rainProbability;

    public void rain(int probability) {
        this.rainProbability = probability;
    }

    public void reset() {
        this.rainProbability = null;
    }

    @Override
    public Optional<Forecast> forecast(LocalDateTime from, LocalDateTime to) {
        Integer probability = rainProbability;
        if (probability == null) {
            return Optional.empty();
        }
        List<HourlyWeather> hours = new ArrayList<>();
        for (LocalDateTime t = from.withMinute(0); t.isBefore(to); t = t.plusHours(1)) {
            hours.add(new HourlyWeather(t, probability, probability >= 70 ? 1.0 : 0.2, 4.0)); // >=70% -> high, 50-69% -> medium
        }
        return Optional.of(new Forecast(hours, "https://api.open-meteo.com/v1/forecast?stub"));
    }
}
