package pl.smartapp.backend.events;

import java.util.Arrays;
import java.util.Optional;

/**
 * Kategorie wydarzeń z EVENT_SCHEMA.md.
 * Stałe Javy są pisane wielkimi literami, a w JSON-ie i w bazie używamy wartości z kontraktu ({@link #value()}).
 */
public enum EventCategory {
    MUZYKA("muzyka"),
    TEATR("teatr"),
    FILM("film"),
    WYSTAWA("wystawa"),
    WARSZTATY("warsztaty"),
    SPORT("sport"),
    SPACER("spacer"),
    SPOTKANIE("spotkanie"),
    NAUKA("nauka"),
    TANIEC("taniec"),
    LITERATURA("literatura"),
    INNE("inne");

    private final String value;

    EventCategory(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<EventCategory> find(String value) {
        return Arrays.stream(values())
                .filter(category -> category.value.equals(value))
                .findFirst();
    }

    /** Używane przy parametrach zapytania - nieznana kategoria kończy się błędem 400. */
    public static EventCategory fromValue(String value) {
        return find(value.trim().toLowerCase())
                .orElseThrow(() -> new IllegalArgumentException("Nieznana kategoria: " + value));
    }
}
