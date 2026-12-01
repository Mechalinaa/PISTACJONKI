package pl.smartapp.backend.weather;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WeatherAssessorTest {

    private static final LocalDateTime FROM = LocalDateTime.parse("2026-12-05T12:00");
    private static final LocalDateTime TO = LocalDateTime.parse("2026-12-05T20:00");

    private static Forecast forecast(HourlyWeather... hours) {
        return new Forecast(List.of(hours), "https://api.open-meteo.com/v1/forecast?test");
    }

    private static HourlyWeather hour(int h, Integer probability, Double mm, Double temp) {
        return new HourlyWeather(LocalDateTime.parse("2026-12-05T12:00").withHour(h), probability, mm, temp);
    }

    @Test
    void thresholdsForRainRisk() {
        assertThat(WeatherAssessor.risk(20, 0.0)).isEqualTo(RainRisk.LOW);
        assertThat(WeatherAssessor.risk(50, 0.0)).isEqualTo(RainRisk.MEDIUM);
        assertThat(WeatherAssessor.risk(10, 0.5)).isEqualTo(RainRisk.MEDIUM);
        assertThat(WeatherAssessor.risk(70, 0.0)).isEqualTo(RainRisk.HIGH);
        assertThat(WeatherAssessor.risk(null, 1.2)).isEqualTo(RainRisk.HIGH);
        assertThat(WeatherAssessor.risk(null, null)).isNull(); // źródło nie podaje - nie zgadujemy "low"
    }

    @Test
    void worstHourDecidesAndSummaryIsOneSentence() {
        WeatherInfo info = WeatherAssessor.assess(forecast(
                hour(12, 10, 0.0, 2.4), hour(15, 60, 0.8, 4.6), hour(18, 30, 0.1, 3.0)), FROM, TO);

        assertThat(info.rainRisk()).isEqualTo(RainRisk.MEDIUM);
        assertThat(info.rainLikely()).isTrue();
        assertThat(info.summary()).isEqualTo(
                "Prognoza Open-Meteo na 12:00–20:00: szansa opadów do 60%, opad do 0,8 mm/h, temperatura 2–5°C.");
        assertThat(info.source()).startsWith("https://api.open-meteo.com/");
    }

    @Test
    void missingValuesAreNoDataNotZero() {
        WeatherInfo info = WeatherAssessor.assess(forecast(hour(12, null, null, null)), FROM, TO);

        assertThat(info.rainRisk()).isNull();
        assertThat(info.rainLikely()).isFalse();
        assertThat(info.summary()).contains("brak danych o opadach").doesNotContain("°C");
    }

    @Test
    void emptyForecastGivesNull() {
        assertThat(WeatherAssessor.assess(forecast(), FROM, TO)).isNull();
    }
}
