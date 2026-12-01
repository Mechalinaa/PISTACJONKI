package pl.smartapp.backend.events.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.format.annotation.DateTimeFormat;
import pl.smartapp.backend.events.EventCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * Parametry zapytania GET /api/events. Każdy jest opcjonalny (null = filtr wyłączony),
 * a podane filtry łączą się warunkiem AND. Listy (category, tags, audience, lang) = "dowolny z podanych".
 *
 * Spring MVC sam tworzy ten record z query params (wiązanie przez konstruktor),
 * np. ?category=muzyka,teatr&indoor=true -> category=[MUZYKA, TEATR], indoor=true.
 *
 * Uwaga na dwa różne "null":
 *  - null w DANYCH wydarzenia = źródło nie podaje (nigdy nie zamieniamy na false/0),
 *  - null w PARAMETRZE zapytania = klient go nie podał -> filtr wyłączony albo wartość domyślna
 *    (includeUnknownPrice, limit). To ustawienia zapytania, nie dane, więc domyślne wartości są tu w porządku.
 */
public record EventFilter(
        /*
         * Wydarzenia, które TRWAJĄ w oknie [from, to). Uwaga: "+" w URL trzeba zakodować jako %2B.
         * Brak obu = dziś (strefa app.time-zone). Pusty wynik w oknie z końcem (to) = zastępstwo:
         * najbliższy dzień z pasującymi wydarzeniami (EventQueryService, docs/EVENTS_API.md).
         */
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
        /* Dowolna z podanych kategorii. */
        List<EventCategory> category,
        /*
         * Mieści się w budżecie: price.min <= maxPrice albo price.isFree = true.
         * Wydarzenia z nieznaną ceną (price.min = null) decyduje includeUnknownPrice.
         */
        @PositiveOrZero BigDecimal maxPrice,
        /* Tylko przy maxPrice: czy pokazywać wydarzenia z nieznaną ceną. Domyślnie true (UI pokaże "brak danych"). */
        Boolean includeUnknownPrice,
        /* true = tylko potwierdzone darmowe, false = tylko potwierdzone płatne. */
        Boolean free,
        /*
         * Punkt startowy: lat i lng razem. Sam punkt = tylko liczymy distanceKm w odpowiedzi,
         * punkt + radiusKm = dodatkowo filtrujemy po odległości.
         */
        @DecimalMin("-90") @DecimalMax("90") Double lat,
        @DecimalMin("-180") @DecimalMax("180") Double lng,
        @Positive Double radiusKm,
        /* true/false - tylko potwierdzona wartość (null w danych nie pasuje do żadnej). */
        Boolean indoor,
        /* Dowolna z grup docelowych, np. audience=seniorzy,rodziny (wartości z audience.groups). */
        List<AudienceGroup> audience,
        /* Wydarzenie ma co najmniej jeden z podanych języków (ISO 639-1). */
        List<String> lang,
        /* Wydarzenie ma co najmniej jeden z podanych tagów (dokładne dopasowanie, bez wielkości liter). */
        List<String> tags,
        /* true = tylko ze znaną godziną rozpoczęcia (planner), false = tylko "sama data". */
        Boolean timeKnown,
        /* Maksymalna liczba wyników (domyślnie 100, najwyżej 500). */
        @Positive @Max(MAX_LIMIT) Integer limit
) {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 500;

    public static EventFilter empty() {
        return new EventFilter(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** Podano punkt startowy - liczymy distanceKm. */
    public boolean hasOrigin() {
        return lat != null && lng != null;
    }

    /** Podano punkt i promień - filtrujemy po odległości. */
    public boolean hasGeoFilter() {
        return hasOrigin() && radiusKm != null;
    }

    public boolean hasNoTimeWindow() {
        return from == null && to == null;
    }

    /** Kopia filtra z innym oknem czasowym (pozostałe filtry bez zmian). */
    public EventFilter withTimeWindow(OffsetDateTime newFrom, OffsetDateTime newTo) {
        return new EventFilter(newFrom, newTo, category, maxPrice, includeUnknownPrice, free, lat, lng, radiusKm,
                indoor, audience, lang, tags, timeKnown, limit);
    }

    public boolean includesUnknownPrice() {
        return includeUnknownPrice == null || includeUnknownPrice;
    }

    public int effectiveLimit() {
        return limit == null ? DEFAULT_LIMIT : limit;
    }

    // Metody @AssertTrue Bean Validation sprawdza jak zwykłe pola (nazwa "isXxx" -> właściwość "xxx").

    @AssertTrue(message = "lat i lng trzeba podać razem")
    public boolean isOriginComplete() {
        return (lat == null) == (lng == null);
    }

    @AssertTrue(message = "radiusKm wymaga punktu startowego (lat i lng)")
    public boolean isRadiusWithOrigin() {
        return radiusKm == null || hasOrigin();
    }

    @AssertTrue(message = "from musi być wcześniej niż to")
    public boolean isTimeWindowValid() {
        return from == null || to == null || from.isBefore(to);
    }

    /**
     * Znormalizowane grupy z EVENT_SCHEMA.md (audience.groups).
     * Wartości "family" i "senior" zostają jako aliasy - tak działał parametr przed EVENT_SCHEMA v2,
     * więc frontend i agent, które już ich używają, nie dostaną nagle 400.
     */
    public enum AudienceGroup {
        DZIECI("dzieci"),
        MLODZIEZ("mlodziez"),
        DOROSLI("dorosli"),
        SENIORZY("seniorzy"),
        RODZINY("rodziny"),
        GLUCHI("gluchi");

        private final String value;

        AudienceGroup(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static AudienceGroup fromValue(String value) {
            String normalized = value.trim().toLowerCase();
            return switch (normalized) {
                case "family" -> RODZINY;
                case "senior" -> SENIORZY;
                default -> Arrays.stream(values())
                        .filter(group -> group.value.equals(normalized))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Nieznana wartość audience: " + value));
            };
        }
    }
}
