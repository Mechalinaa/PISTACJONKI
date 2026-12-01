package pl.smartapp.backend.weather;

/**
 * Pogoda w odpowiedzi planu.
 *
 * @param summary  jedno zdanie po polsku, np. "Prognoza na 12:00–20:00: szansa opadów do 60%, ..."
 * @param rainRisk low | medium | high; null = prognoza nie podaje opadów
 * @param source   link do zapytania Open-Meteo, z którego pochodzi prognoza
 */
public record WeatherInfo(String summary, RainRisk rainRisk, String source) {

    /** Medium albo high = proponujemy wariant pod dachem (Plan B). */
    public boolean rainLikely() {
        return rainRisk == RainRisk.MEDIUM || rainRisk == RainRisk.HIGH;
    }
}
