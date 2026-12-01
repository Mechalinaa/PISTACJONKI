package pl.smartapp.backend.events;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.jpa.domain.Specification;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventFilter.AudienceGroup;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Filtry GET /api/events jako Specifications: jeden filtr = jedna mała metoda,
 * a {@link #from(EventFilter)} skleja aktywne filtry warunkiem AND (plus zawsze {@link #notDuplicate()}).
 *
 * Zasada null: SQL-owe porównanie z NULL nigdy nie jest prawdziwe, więc wydarzenie
 * z nieznaną wartością (np. indoor = NULL) nie przejdzie przez filtr indoor=true ani indoor=false.
 * Dokładnie tego chcemy: filtr wymaga potwierdzonej informacji.
 */
final class EventSpecifications {

    private static final double EARTH_RADIUS_KM = GeoDistance.EARTH_RADIUS_KM;
    private static final double DEG_TO_RAD = GeoDistance.DEG_TO_RAD;

    private EventSpecifications() {
    }

    static Specification<Event> from(EventFilter filter) {
        List<Specification<Event>> specs = new ArrayList<>();
        specs.add(notDuplicate()); // zawsze - z tej metody korzystają wszystkie wyszukiwania (też agent)
        if (filter.from() != null) specs.add(endsAfter(filter.from()));
        if (filter.to() != null) specs.add(startsBefore(filter.to()));
        if (filter.category() != null && !filter.category().isEmpty()) specs.add(categoryIn(filter.category()));
        if (filter.maxPrice() != null) specs.add(withinBudget(filter.maxPrice(), filter.includesUnknownPrice()));
        if (filter.free() != null) specs.add(isFree(filter.free()));
        if (filter.hasGeoFilter()) specs.add(withinRadius(filter.lat(), filter.lng(), filter.radiusKm()));
        if (filter.indoor() != null) specs.add(indoor(filter.indoor()));
        if (isPresent(filter.audience())) specs.add(audienceAnyOf(filter.audience()));
        if (isPresent(filter.lang())) specs.add(anyLanguage(filter.lang()));
        if (isPresent(filter.tags())) specs.add(anyTag(filter.tags()));
        if (filter.timeKnown() != null) specs.add(timeKnown(filter.timeKnown()));
        return Specification.allOf(specs); // pusta lista = brak warunków
    }

    /**
     * Pomija kopie tego samego wydarzenia z innych ogłoszeń/źródeł (oznacza je EventDuplicateService).
     * W wynikach zostaje tylko wydarzenie główne; kopia jest dalej dostępna pod GET /api/events/{id}.
     */
    static Specification<Event> notDuplicate() {
        return (root, query, cb) -> cb.isNull(root.get("duplicateOf"));
    }

    private static boolean isPresent(List<?> values) {
        return values != null && !values.isEmpty();
    }

    /**
     * Wydarzenie trwa jeszcze po chwili "from".
     * Gdy koniec jest nieznany (end = NULL), nie zakładamy, jak długo trwa - wymagamy, żeby zaczęło się od "from".
     */
    static Specification<Event> endsAfter(OffsetDateTime from) {
        return endsAfter(from.toInstant());
    }

    static Specification<Event> endsAfter(Instant instant) {
        return (root, query, cb) -> cb.or(
                cb.and(cb.isNotNull(root.get("end")), cb.greaterThan(root.get("end"), instant)),
                cb.and(cb.isNull(root.get("end")), cb.greaterThanOrEqualTo(root.get("start"), instant)));
    }

    /** Wydarzenie zaczyna się przed końcem okna "to". */
    static Specification<Event> startsBefore(OffsetDateTime to) {
        Instant instant = to.toInstant();
        return (root, query, cb) -> cb.lessThan(root.get("start"), instant);
    }

    /** Zastępstwo: szukamy pierwszego wydarzenia, które zaczyna się od tej chwili. */
    static Specification<Event> startsAtOrAfter(Instant instant) {
        return (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("start"), instant);
    }

    static Specification<Event> categoryIn(List<EventCategory> categories) {
        return (root, query, cb) -> root.get("category").in(categories);
    }

    /**
     * Mieści się w budżecie (BACKEND_EVENTS_SPEC.md §3): najtańszy bilet price.min <= maxPrice
     * albo potwierdzone darmowe (isFree = true, nawet bez kwoty).
     *
     * Nieznana cena (price.min = NULL) NIE jest traktowana jak 0 - to osobna decyzja klienta:
     * includeUnknownPrice=true dołącza takie wydarzenia (w JSON-ie dalej mają price.min = null,
     * więc UI pokaże "brak danych"), false je pomija.
     */
    static Specification<Event> withinBudget(BigDecimal maxPrice, boolean includeUnknownPrice) {
        return (root, query, cb) -> {
            Path<BigDecimal> min = root.get("price").get("min");
            Predicate knownAndCheapEnough = cb.and(cb.isNotNull(min), cb.lessThanOrEqualTo(min, maxPrice));
            Predicate confirmedFree = cb.isTrue(root.get("price").get("isFree"));
            return includeUnknownPrice
                    ? cb.or(knownAndCheapEnough, confirmedFree, cb.isNull(min))
                    : cb.or(knownAndCheapEnough, confirmedFree);
        };
    }

    static Specification<Event> isFree(boolean free) {
        return (root, query, cb) -> cb.equal(root.get("price").get("isFree"), free);
    }

    static Specification<Event> indoor(boolean indoor) {
        return (root, query, cb) -> cb.equal(root.get("indoor"), indoor);
    }

    static Specification<Event> timeKnown(boolean timeKnown) {
        return (root, query, cb) -> cb.equal(root.get("timeKnown"), timeKnown);
    }

    /**
     * Wydarzenie jest dla dowolnej z podanych grup: grupa jest w audience.groups.
     * Dwie grupy mają też starsze flagi z EVENT_SCHEMA v1 (mock ich używa, a nie groups):
     * rodziny <-> familyFriendly = true, seniorzy <-> seniorFriendly = true.
     * To ta sama reguła co w słowniku etykiet (pref.family, pref.seniors w V3__seed_labels.sql).
     * Flaga NULL nie pasuje - "nie wiadomo" to nie "tak".
     */
    static Specification<Event> audienceAnyOf(List<AudienceGroup> groups) {
        String[] wanted = groups.stream().map(AudienceGroup::value).distinct().toArray(String[]::new);
        return (root, query, cb) -> {
            Path<Object> audience = root.get("audience");
            List<Predicate> anyOf = new ArrayList<>();
            anyOf.add(((HibernateCriteriaBuilder) cb).arrayIntersects(audience.<String[]>get("groups"), wanted));
            if (groups.contains(AudienceGroup.RODZINY)) anyOf.add(cb.isTrue(audience.get("familyFriendly")));
            if (groups.contains(AudienceGroup.SENIORZY)) anyOf.add(cb.isTrue(audience.get("seniorFriendly")));
            return cb.or(anyOf.toArray(Predicate[]::new));
        };
    }

    /** Część wspólna tablic: PostgreSQL "languages && ARRAY[...]" przez funkcję Hibernate 7. */
    static Specification<Event> anyLanguage(List<String> languages) {
        return anyOf("languages", languages);
    }

    /**
     * Dowolny z podanych tagów. Tagi to wolny tekst ze źródeł, więc to dopasowanie przybliżone:
     * brak tagu nie znaczy, że wydarzenie nie pasuje (patrz mapping_note w słowniku etykiet).
     */
    static Specification<Event> anyTag(List<String> tags) {
        return anyOf("tags", tags);
    }

    /** column && ARRAY[...] - wartości porównujemy po trim + lower-case (tak zapisują je scrapery). */
    private static Specification<Event> anyOf(String arrayAttribute, List<String> values) {
        String[] wanted = values.stream().map(v -> v.trim().toLowerCase()).distinct().toArray(String[]::new);
        return (root, query, cb) -> ((HibernateCriteriaBuilder) cb)
                .arrayIntersects(root.<String[]>get(arrayAttribute), wanted);
    }

    /**
     * Odległość po sferze bez PostGIS. Zamiast liczyć kąt (acos) porównujemy jego cosinus:
     * odległość <= r  <=>  sin(φ0)sin(φ) + cos(φ0)cos(φ)cos(λ - λ0) >= cos(r / R).
     * Bez acos nie ma ryzyka błędu "input out of range" przy zaokrągleniach do 1.0000001.
     * Wydarzenia bez współrzędnych (NULL) odpadają.
     * Przy dużej liczbie wydarzeń można dodać wstępny filtr prostokątem (lat/lng BETWEEN) pod indeks.
     */
    static Specification<Event> withinRadius(double lat, double lng, double radiusKm) {
        double phi0 = lat * DEG_TO_RAD;
        double lambda0 = lng * DEG_TO_RAD;
        double minCos = Math.cos(radiusKm / EARTH_RADIUS_KM);
        return (root, query, cb) -> {
            HibernateCriteriaBuilder hcb = (HibernateCriteriaBuilder) cb;
            Path<Double> latPath = root.get("venue").get("lat");
            Path<Double> lngPath = root.get("venue").get("lng");
            Expression<Double> phi = hcb.prod(latPath, DEG_TO_RAD);
            Expression<Double> lambda = hcb.prod(lngPath, DEG_TO_RAD);

            Expression<Double> cosAngle = hcb.sum(
                    hcb.prod(hcb.sin(phi), Math.sin(phi0)),
                    hcb.prod(hcb.prod(hcb.cos(phi), Math.cos(phi0)), hcb.cos(hcb.diff(lambda, lambda0))));

            return cb.and(cb.isNotNull(latPath), cb.isNotNull(lngPath), cb.ge(cosAngle, minCos));
        };
    }
}
