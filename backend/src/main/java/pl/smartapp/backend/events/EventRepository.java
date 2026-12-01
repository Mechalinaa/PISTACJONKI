package pl.smartapp.backend.events;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * JpaRepository daje CRUD (findById, saveAll, count...),
 * JpaSpecificationExecutor - findAll(Specification, Sort) do dynamicznych filtrów.
 * Repozytorium jest package-private: inne moduły korzystają z EventQueryService, nie z bazy bezpośrednio.
 */
interface EventRepository extends JpaRepository<Event, String>, JpaSpecificationExecutor<Event> {
}
