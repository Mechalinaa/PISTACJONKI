package pl.smartapp.backend.weather;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Prognoza godzinowa -> ryzyko deszczu i jedno zdanie opisu. Czysta logika, bez HTTP i Springa.
 *
 * Progi (dla najgorszej godziny w oknie planu):
 *  - high:   szansa opadu >= 70% albo opad >= 1,0 mm/h,
 *  - medium: szansa opadu >= 50% albo opad >= 0,5 mm/h,
 *  - low:    poniżej,
 *  - null:   źródło nie podało ani szansy, ani sumy opadu dla żadnej godziny.
 * Medium i high oznaczają ryzyko deszczu -> planner dokłada wariant pod dachem.
 */
public final class WeatherAssessor {

    static final int MEDIUM_PROBABILITY = 50;
    static final int HIGH_PROBABILITY = 70;
    static final double MEDIUM_MM = 0.5;
    static final double HIGH_MM = 1.0;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private WeatherAssessor() {
    }

    /** null, gdy prognoza nie ma żadnej godziny w oknie. */
    public static WeatherInfo assess(Forecast forecast, LocalDateTime from, LocalDateTime to) {
        if (forecast == null || forecast.hours().isEmpty()) {
            return null;
        }
        List<HourlyWeather> hours = forecast.hours();
        Integer maxProbability = hours.stream().map(HourlyWeather::precipitationProbability)
                .filter(Objects::nonNull).max(Integer::compare).orElse(null);
        Double maxMm = hours.stream().map(HourlyWeather::precipitationMm)
                .filter(Objects::nonNull).max(Double::compare).orElse(null);
        Double minTemp = hours.stream().map(HourlyWeather::temperatureC)
                .filter(Objects::nonNull).min(Double::compare).orElse(null);
        Double maxTemp = hours.stream().map(HourlyWeather::temperatureC)
                .filter(Objects::nonNull).max(Double::compare).orElse(null);

        RainRisk risk = risk(maxProbability, maxMm);
        String summary = "Prognoza Open-Meteo na " + HOUR.format(from) + "–" + endHour(from, to) + ": "
                + precipitation(maxProbability, maxMm) + temperature(minTemp, maxTemp) + ".";
        return new WeatherInfo(summary, risk, forecast.sourceUrl());
    }

    static RainRisk risk(Integer maxProbability, Double maxMm) {
        if (maxProbability == null && maxMm == null) {
            return null;
        }
        int probability = maxProbability == null ? 0 : maxProbability;
        double mm = maxMm == null ? 0 : maxMm;
        if (probability >= HIGH_PROBABILITY || mm >= HIGH_MM) {
            return RainRisk.HIGH;
        }
        if (probability >= MEDIUM_PROBABILITY || mm >= MEDIUM_MM) {
            return RainRisk.MEDIUM;
        }
        return RainRisk.LOW;
    }

    /** Północ następnego dnia pokazujemy jako "24:00", a nie "00:00". */
    private static String endHour(LocalDateTime from, LocalDateTime to) {
        boolean midnightNextDay = to.toLocalTime().equals(LocalTime.MIDNIGHT) && to.toLocalDate().isAfter(from.toLocalDate());
        return midnightNextDay ? "24:00" : HOUR.format(to);
    }

    private static String precipitation(Integer maxProbability, Double maxMm) {
        if (maxProbability == null && maxMm == null) {
            return "brak danych o opadach";
        }
        StringBuilder text = new StringBuilder();
        if (maxProbability != null) {
            text.append("szansa opadów do ").append(maxProbability).append("%");
        }
        if (maxMm != null) {
            if (!text.isEmpty()) {
                text.append(", ");
            }
            text.append(maxMm == 0 ? "bez opadu w prognozie" : "opad do " + decimal(maxMm) + " mm/h");
        }
        return text.toString();
    }

    private static String temperature(Double min, Double max) {
        if (min == null || max == null) {
            return "";
        }
        long low = Math.round(min);
        long high = Math.round(max);
        return low == high ? ", temperatura ok. " + low + "°C" : ", temperatura " + low + "–" + high + "°C";
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value).replace('.', ',');
    }
}
