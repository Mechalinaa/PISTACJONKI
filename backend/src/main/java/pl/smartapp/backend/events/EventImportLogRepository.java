package pl.smartapp.backend.events;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

interface EventImportLogRepository extends JpaRepository<EventImportLog, Long> {

    /** Ostatni import każdego źródła - do GET /api/events/sources. */
    interface LastImport {
        String getSource();

        Instant getLastImportedAt();
    }

    @Query("select l.sourceKey as source, max(l.importedAt) as lastImportedAt from EventImportLog l group by l.sourceKey")
    List<LastImport> lastImports();
}
