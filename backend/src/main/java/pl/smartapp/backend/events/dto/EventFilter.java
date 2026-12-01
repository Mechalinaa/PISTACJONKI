package pl.smartapp.backend.events.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.format.annotation.DateTimeFormat;
import pl.smartapp.backend.events.EventCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Parametry zapytania GET /api/events. Każdy jest opcjonalny (null = filtr wyłączony),
 * a podane filtry łączą się warunkiem AND.
 *
 * Spring MVC sam tworzy ten record z query params (wiązanie przez konstruktor),
 * np. ?category=muzyka,teatr&indoor=true -> category=[MUZYKA, TEATR], indoor=true.
 */
public record EventFilter(
        /* Wydarzenia, które TRWAJĄ w oknie [from, to). Uwaga: "+" w URL trzeba zakodować jako %2B. */
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
        /* Dowolna z podanych kategorii. */
        List<EventCategory> category,
        /* price.min <= maxPrice; wydarzenia z nieznaną ceną są pomijane. */
        @PositiveOrZero BigDecimal maxPrice,
        /* true = tylko potwierdzone darmowe, false = tylko potwierdzone płatne. */
        Boolean free,
        /* Promień od punktu - wszystkie trzy parametry razem. */
        @DecimalMin("-90") @DecimalMax("90") Double lat,
        @DecimalMin("-180") @DecimalMax("180") Double lng,
        @Positive Double radiusKm,
        /* true/false - tylko potwierdzona wartość (null w danych nie pasuje do żadnej). */
        Boolean indoor,
        /* family -> familyFriendly = true, senior -> seniorFriendly = true. */
        AudienceType audience,
        /* Wydarzenie ma co najmniej jeden z podanych języków (ISO 639-1). */
        List<String> lang
) {

    public static EventFilter empty() {
        return new EventFilter(null, null, null, null, null, null, null, null, null, null, null);
    }

    public boolean hasGeoFilter() {
        return lat != null && lng != null && radiusKm != null;
    }

    // Metody @AssertTrue Bean Validation sprawdza jak zwykłe pola (nazwa "isXxx" -> właściwość "xxx").

    @AssertTrue(message = "lat, lng i radiusKm trzeba podać razem")
    public boolean isGeoComplete() {
        boolean any = lat != null || lng != null || radiusKm != null;
        return !any || hasGeoFilter();
    }

    @AssertTrue(message = "from musi być wcześniej niż to")
    public boolean isTimeWindowValid() {
        return from == null || to == null || from.isBefore(to);
    }

    public enum AudienceType {
        FAMILY, SENIOR;

        public static AudienceType fromValue(String value) {
            return switch (value.trim().toLowerCase()) {
                case "family" -> FAMILY;
                case "senior" -> SENIOR;
                default -> throw new IllegalArgumentException("Nieznana wartość audience: " + value);
            };
        }
    }
}
