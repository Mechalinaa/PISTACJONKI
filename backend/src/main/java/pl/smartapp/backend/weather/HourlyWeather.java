package pl.smartapp.backend.weather;

import java.time.LocalDateTime;

/**
 * Jedna godzina prognozy (czas lokalny Europe/Warsaw). Każde pole może być null - Open-Meteo
 * zwraca null, gdy model nie liczy danej wartości; nie zamieniamy tego na 0.
 *
 * @param precipitationProbability szansa na opad w %, 0-100
 * @param precipitationMm          suma opadu w tej godzinie, mm
 * @param temperatureC             temperatura 2 m nad ziemią, °C
 */
public record HourlyWeather(
        LocalDateTime time,
        Integer precipitationProbability,
        Double precipitationMm,
        Double temperatureC
) {
}
