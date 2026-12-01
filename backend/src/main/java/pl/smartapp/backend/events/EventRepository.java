package pl.smartapp.backend.events;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * JpaRepository daje CRUD (findById, saveAll, count...),
 * JpaSpecificationExecutor - findAll(Specification, Sort) do dynamicznych filtrów.
 * Repozytorium jest package-private: inne moduły korzystają z EventQueryService, nie z bazy bezpośrednio.
 */
interface EventRepository extends JpaRepository<Event, String>, JpaSpecificationExecutor<Event> {

    /** Które z podanych id już są w bazie - import liczy na tej podstawie inserted / updated. */
    @Query("select e.id from Event e where e.id in :ids")
    List<String> findExistingIds(@Param("ids") Collection<String> ids);

    /** Id wydarzeń źródła, które zaczynają się w [from, to) - kandydaci do usunięcia przy imporcie. */
    @Query("select e.id from Event e where e.sourceKey = :source and e.start >= :from and e.start < :to")
    List<String> findIdsBySourceStartingBetween(@Param("source") String source,
                                                @Param("from") Instant from,
                                                @Param("to") Instant to);

    /** Statystyki jednego źródła - do GET /api/events/sources. */
    interface SourceStats {
        String getSource();

        String getName();

        long getCount();

        long getUpcomingCount();

        Instant getLastFetchedAt();

        Instant getLastUpdatedAt();
    }

    /**
     * "Nadchodzące" = jeszcze się nie skończyły (koniec, a gdy go brak - start, jest >= teraz),
     * więc trwająca wystawa też się liczy. name = nazwa instytucji z source.name (max() tylko po to,
     * żeby wybrać jedną, gdyby wydarzenia jednego źródła miały różne nazwy).
     */
    @Query("""
            select e.sourceKey as source,
                   max(e.source.name) as name,
                   count(e) as count,
                   coalesce(sum(case when coalesce(e.end, e.start) >= :now then 1 else 0 end), 0) as upcomingCount,
                   max(e.fetchedAt) as lastFetchedAt,
                   max(e.updatedAt) as lastUpdatedAt
            from Event e
            group by e.sourceKey""")
    List<SourceStats> sourceStats(@Param("now") Instant now);
}
