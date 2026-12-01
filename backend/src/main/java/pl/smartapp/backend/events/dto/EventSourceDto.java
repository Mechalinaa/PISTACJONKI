package pl.smartapp.backend.events.dto;

import java.time.OffsetDateTime;

/**
 * Jedno źródło danych w GET /api/events/sources - do debugowania i do slajdu „skąd mamy dane”.
 *
 * @param source         prefiks id wydarzeń, np. "gak"
 * @param name           nazwa instytucji z source.name wydarzeń; null, gdy źródło nie ma już żadnych wydarzeń
 * @param count          wszystkie wydarzenia źródła w bazie
 * @param upcomingCount  wydarzenia, które jeszcze się nie skończyły (trwające też się liczą)
 * @param lastFetchedAt  najpóźniejsze fetchedAt wydarzeń = kiedy scraper ostatnio pobrał dane
 * @param lastImportedAt ostatni import/seed tego źródła (dziennik importów); dla danych bez dziennika
 *                       (goła tablica, np. mock na dev) - ostatnia zmiana wydarzenia w bazie
 */
public record EventSourceDto(
        String source,
        String name,
        long count,
        long upcomingCount,
        OffsetDateTime lastFetchedAt,
        OffsetDateTime lastImportedAt
) {
}
