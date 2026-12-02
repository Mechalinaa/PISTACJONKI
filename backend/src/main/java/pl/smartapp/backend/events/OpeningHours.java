package pl.smartapp.backend.events;

import java.util.List;

/**
 * Godziny otwarcia wystawy ze źródła (EVENT_SCHEMA.md v4) - kolumna JSONB opening_hours (migracja V7).
 * Nie filtrujemy po nich w SQL, więc wystarczy JSONB (jak accessibility i raw).
 *
 * @param from/to "HH:mm"
 * @param days    kody dni mon..sun albo null = źródło nie mówi, w które dni
 * @param text    oryginalny fragment strony
 */
public record OpeningHours(
        String from,
        String to,
        List<String> days,
        String text
) {
}
