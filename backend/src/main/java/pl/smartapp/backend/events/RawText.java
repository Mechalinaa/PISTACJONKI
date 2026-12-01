package pl.smartapp.backend.events;

/**
 * Oryginalny tekst daty i godziny ze źródła (pole raw z EVENT_SCHEMA.md), np. "04 marzec - 16 grudzień".
 * Przechowywany w kolumnie JSONB raw - nie filtrujemy po nim, służy do debugowania
 * i do pokazania w UI "źródło mówi: ...", gdy timeKnown = false.
 */
public record RawText(
        String dateText,
        String timeText
) {
}
