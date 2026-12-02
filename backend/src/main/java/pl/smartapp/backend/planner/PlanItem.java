package pl.smartapp.backend.planner;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.TravelEstimator.Mode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Element harmonogramu. W JSON-ie pole "type" = event | travel | break, elementy w kolejności czasu.
 * Wszystkie klucze są zawsze obecne (null = brak danych w źródle albo nie dotyczy).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = PlanItem.EventItem.class, name = "event"),
        @JsonSubTypes.Type(value = PlanItem.TravelItem.class, name = "travel"),
        @JsonSubTypes.Type(value = PlanItem.BreakItem.class, name = "break")
})
public sealed interface PlanItem {

    OffsetDateTime start();

    OffsetDateTime end();

    /**
     * Wydarzenie z bazy. start/end to czas pobytu w planie: dla zwykłego wydarzenia = godziny ze źródła,
     * dla elastycznego slotu (wystawa trwająca cały dzień) = proponowana wizyta (flexible = true).
     *
     * @param endEstimated true = źródło nie podaje końca, przyjęliśmy domyślną długość (szacunek)
     * @param flexible     true = wydarzenie trwa dłużej (np. wystawa 10-18); start/end to proponowana wizyta (szacunek)
     * @param why          jedno zdanie: dlaczego to wydarzenie
     * @param warnings     braki danych i rzeczy do sprawdzenia ("dostęp dla wózków: brak danych w źródle...")
     * @param openingHours godziny otwarcia wystawy ze źródła, gdy wizyta jest w nich ułożona (flexible = true,
     *                     eventStart/eventEnd = godziny otwarcia tego dnia); null = zwykłe wydarzenie
     */
    record EventItem(
            OffsetDateTime start,
            OffsetDateTime end,
            String eventId,
            String title,
            String category,
            boolean endEstimated,
            boolean flexible,
            OffsetDateTime eventStart,
            OffsetDateTime eventEnd,
            VenueInfo venue,
            PriceInfo price,
            Boolean indoor,
            Boolean registrationRequired,
            String url,
            String bookingUrl,
            String why,
            List<String> warnings,
            EventDto.OpeningHoursDto openingHours
    ) implements PlanItem {
    }

    /** Dojazd - zawsze szacunek (estimated = true). fromEventId null = z punktu startu. */
    record TravelItem(
            OffsetDateTime start,
            OffsetDateTime end,
            String fromEventId,
            String toEventId,
            Mode mode,
            double distanceKm,
            int minutes,
            boolean estimated,
            String mapsUrl
    ) implements PlanItem {
    }

    /** Przerwa (luka >= 45 min). Nie wskazujemy lokali - tylko czas. */
    record BreakItem(
            OffsetDateTime start,
            OffsetDateTime end,
            int minutes,
            String reason
    ) implements PlanItem {
    }

    /** Miejsce jak w źródle; lat/lng null = brak współrzędnych (takie wydarzenie nie trafia do harmonogramu). */
    record VenueInfo(String name, String address, String district, Double lat, Double lng) {
    }

    /**
     * Cena jak w źródle + gotowy tekst. null w min/max/isFree = źródło nie podaje (tekst: "brak danych o cenie").
     *
     * @param text "bezpłatne" | "30 zł" | "30–45 zł" | "do 45 zł" | "płatne, brak danych o cenie" | "brak danych o cenie"
     */
    record PriceInfo(String text, BigDecimal min, BigDecimal max, Boolean isFree, String raw) {
    }
}
