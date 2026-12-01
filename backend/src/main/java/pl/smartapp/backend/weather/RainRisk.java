package pl.smartapp.backend.weather;

import com.fasterxml.jackson.annotation.JsonValue;

/** Ryzyko deszczu w godzinach planu. W JSON-ie małymi literami: low | medium | high. */
public enum RainRisk {
    LOW, MEDIUM, HIGH;

    @JsonValue
    public String value() {
        return name().toLowerCase();
    }
}
