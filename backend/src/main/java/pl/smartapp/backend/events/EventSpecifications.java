package pl.smartapp.backend.events;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.jpa.domain.Specification;
import pl.smartapp.backend.events.dto.EventFilter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Filtry GET /api/events jako Specifications: jeden filtr = jedna mała metoda,
 * a {@link #from(EventFilter)} skleja aktywne filtry warunkiem AND.
 *
 * Zasada null: SQL-owe porównanie z NULL nigdy nie jest prawdziwe, więc wydarzenie
 * z nieznaną wartością (np. indoor = NULL) nie przejdzie przez filtr indoor=true ani indoor=false.
 * Dokładnie tego chcemy: filtr wymaga potwierdzonej informacji.
 */
final class EventSpecifications {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double DEG_TO_RAD = Math.PI / 180.0;

    private EventSpecifications() {
    }

    static Specification<Event> from(EventFilter filter) {
        List<Specification<Event>> specs = new ArrayList<>();
        if (filter.from() != null) specs.add(endsAfter(filter.from()));
        if (filter.to() != null) specs.add(startsBefore(filter.to()));
        if (filter.category() != null && !filter.category().isEmpty()) specs.add(categoryIn(filter.category()));
        if (filter.maxPrice() != null) specs.add(minPriceAtMost(filter.maxPrice()));
        if (filter.free() != null) specs.add(isFree(filter.free()));
        if (filter.hasGeoFilter()) specs.add(withinRadius(filter.lat(), filter.lng(), filter.radiusKm()));
        if (filter.indoor() != null) specs.add(indoor(filter.indoor()));
        if (filter.audience() != null) specs.add(audience(filter.audience()));
        if (filter.lang() != null && !filter.lang().isEmpty()) specs.add(anyLanguage(filter.lang()));
        return Specification.allOf(specs); // pusta lista = brak warunków
    }

    /**
     * Wydarzenie trwa jeszcze po chwili "from".
     * Gdy koniec jest nieznany (end = NULL), nie zakładamy, jak długo trwa - wymagamy, żeby zaczęło się od "from".
     */
    static Specification<Event> endsAfter(OffsetDateTime from) {
        Instant instant = from.toInstant();
        return (root, query, cb) -> cb.or(
                cb.and(cb.isNotNull(root.get("end")), cb.greaterThan(root.get("end"), instant)),
                cb.and(cb.isNull(root.get("end")), cb.greaterThanOrEqualTo(root.get("start"), instant)));
    }

    /** Wydarzenie zaczyna się przed końcem okna "to". */
    static Specification<Event> startsBefore(OffsetDateTime to) {
        Instant instant = to.toInstant();
        return (root, query, cb) -> cb.lessThan(root.get("start"), instant);
    }

    static Specification<Event> categoryIn(List<EventCategory> categories) {
        return (root, query, cb) -> root.get("category").in(categories);
    }

    /** Porównujemy najtańszy bilet (price.min). Cena NULL = nieznana -> pomijamy. */
    static Specification<Event> minPriceAtMost(BigDecimal maxPrice) {
        return (root, query, cb) -> {
            Path<BigDecimal> min = root.get("price").get("min");
            return cb.and(cb.isNotNull(min), cb.lessThanOrEqualTo(min, maxPrice));
        };
    }

    static Specification<Event> isFree(boolean free) {
        return (root, query, cb) -> cb.equal(root.get("price").get("isFree"), free);
    }

    static Specification<Event> indoor(boolean indoor) {
        return (root, query, cb) -> cb.equal(root.get("indoor"), indoor);
    }

    static Specification<Event> audience(EventFilter.AudienceType type) {
        String flag = switch (type) {
            case FAMILY -> "familyFriendly";
            case SENIOR -> "seniorFriendly";
        };
        return (root, query, cb) -> cb.isTrue(root.get("audience").get(flag));
    }

    /** Część wspólna tablic: PostgreSQL "languages && ARRAY[...]" przez funkcję Hibernate 7. */
    static Specification<Event> anyLanguage(List<String> languages) {
        String[] wanted = languages.stream().map(l -> l.trim().toLowerCase()).toArray(String[]::new);
        return (root, query, cb) -> ((HibernateCriteriaBuilder) cb)
                .arrayIntersects(root.<String[]>get("languages"), wanted);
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
