package pl.smartapp.backend.weather;

import java.util.List;

/**
 * Prognoza godzinowa dla Gdańska w żądanym przedziale.
 *
 * @param hours     godziny w kolejności czasu (tylko te, które źródło podało)
 * @param sourceUrl adres zapytania do Open-Meteo - link do źródła danych w odpowiedzi planu
 */
public record Forecast(List<HourlyWeather> hours, String sourceUrl) {
}
