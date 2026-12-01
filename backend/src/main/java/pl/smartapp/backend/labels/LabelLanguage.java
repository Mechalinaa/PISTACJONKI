package pl.smartapp.backend.labels;

import pl.smartapp.backend.common.error.ApiException;

/** Języki nazw etykiet: persony senior / student (pl), turysta (en), osoba z Ukrainy (uk). */
public enum LabelLanguage {
    PL,
    EN,
    UK;

    /** Brak parametru = polski. Nieznany język = 400 (zamiast cichego fallbacku, żeby błąd frontu był widoczny). */
    public static LabelLanguage fromParam(String value) {
        if (value == null || value.isBlank()) {
            return PL;
        }
        return switch (value.trim().toLowerCase()) {
            case "pl" -> PL;
            case "en" -> EN;
            case "uk" -> UK;
            default -> throw ApiException.badRequest("UNSUPPORTED_LANGUAGE",
                    "Nieobsługiwany język '" + value + "'. Dozwolone: pl, en, uk.");
        };
    }
}
