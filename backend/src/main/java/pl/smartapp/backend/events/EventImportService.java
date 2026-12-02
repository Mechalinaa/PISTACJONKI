package pl.smartapp.backend.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.events.EventIngestService.Rejected;
import pl.smartapp.backend.events.EventIngestService.Validated;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Import paczki jednego źródła (docs/BACKEND_EVENTS_SPEC.md §2). Używany przez
 * POST /api/admin/events/import (Mode.API) i przez seed z plików data/events_*.json (Mode.SEED).
 *
 * Wszystko w jednej transakcji:
 *  1. walidacja każdego wydarzenia osobno (EventIngestService) + id musi zaczynać się od "{source}-";
 *  2. upsert po id (liczymy, które id już były: inserted vs updated);
 *  3. usunięcie nieaktualnych: wydarzenia tego źródła, które ZACZYNAJĄ SIĘ w range (daty lokalne, to włącznie),
 *     a nie ma ich w paczce. Wydarzenia odrzucone przez walidację też "są w paczce" - nie kasujemy ich
 *     poprzedniej wersji z bazy, bo źródło nadal je ma (tylko tym razem coś się nie sparsowało);
 *  4. zabezpieczenie: 0 poprawnych wydarzeń, a import skasowałby coś z bazy -> 409 (chyba że allowEmpty).
 *     Chroni przed wyczyszczeniem bazy przez zepsuty scraper;
 *  5. przeliczenie duplikatów we wszystkich źródłach (EventDuplicateService) - nowa paczka mogła dodać
 *     kopię wydarzenia z innego źródła albo usunąć wydarzenie główne, którego kopie mają się znów pokazać;
 *  6. wpis do dziennika importów (event_imports) i podsumowanie w logu - bez treści wydarzeń.
 */
@Slf4j
@Service
public class EventImportService {

    /** API: usuwa nieaktualne; allowEmpty = zgoda na wyczyszczenie zakresu pustą paczką. SEED: tylko zapis. */
    public record Mode(EventImportLog.Origin origin, boolean removeStale, boolean allowEmpty) {

        public static Mode api(boolean allowEmpty) {
            return new Mode(EventImportLog.Origin.API, true, allowEmpty);
        }

        /** Seed działa tylko na pustej tabeli, więc nie ma czego usuwać. */
        public static final Mode SEED = new Mode(EventImportLog.Origin.SEED, false, false);
    }

    /**
     * Odrzucone wydarzenie w odpowiedzi. reason = errors złączone w jeden tekst - czyta go CLI scrapera
     * (scrapers/core/cli.py wypisuje "id: reason").
     */
    public record RejectedEvent(int index, String id, List<String> errors, String reason) {

        static RejectedEvent of(Rejected rejected) {
            return new RejectedEvent(rejected.index(), rejected.id(), rejected.errors(),
                    String.join("; ", rejected.errors()));
        }
    }

    public record ImportResult(String source, int inserted, int updated, int removed, List<RejectedEvent> rejected) {
    }

    private final EventIngestService ingestService;
    private final EventRepository repository;
    private final EventImportLogRepository logRepository;
    private final EventDuplicateService duplicateService;
    private final Clock clock;
    private final ZoneId zone;

    EventImportService(EventIngestService ingestService, EventRepository repository,
                       EventImportLogRepository logRepository, EventDuplicateService duplicateService,
                       Clock clock, @Value("${app.time-zone}") ZoneId zone) {
        this.ingestService = ingestService;
        this.repository = repository;
        this.logRepository = logRepository;
        this.duplicateService = duplicateService;
        this.clock = clock;
        this.zone = zone;
    }

    @Transactional
    public ImportResult importBatch(ImportBatch batch, Mode mode) {
        String source = batch.source();
        Validated validated = ingestService.validate(batch.events(), source);
        List<Event> valid = validated.valid();
        Set<String> validIds = new HashSet<>(valid.stream().map(Event::getId).toList());

        // inserted / updated - liczymy przed zapisem, bo potem wszystkie id już są w bazie.
        int updated = validIds.isEmpty() ? 0 : repository.findExistingIds(validIds).size();
        int inserted = valid.size() - updated;

        List<String> stale = mode.removeStale() ? findStale(batch, validIds, validated.rejected()) : List.of();
        if (valid.isEmpty() && !stale.isEmpty() && !mode.allowEmpty()) {
            log.warn("Import {} odrzucony: 0 poprawnych wydarzeń (otrzymano {}), a usunięcie objęłoby {} wydarzeń "
                    + "z zakresu {}..{}", source, batch.events().size(), stale.size(), batch.from(), batch.to());
            throw ApiException.of(HttpStatus.CONFLICT, "EMPTY_IMPORT",
                    "Paczka nie zawiera żadnego poprawnego wydarzenia, a w bazie jest " + stale.size()
                            + " wydarzeń źródła '" + source + "' w zakresie " + batch.from() + ".." + batch.to()
                            + ". Import usunąłby je wszystkie - to zwykle oznacza zepsuty scraper. "
                            + "Jeśli to zamierzone, wyślij ponownie z ?allowEmpty=true.",
                    Map.of("wouldRemove", stale.size(),
                            "rejected", validated.rejected().stream().map(RejectedEvent::of).toList()));
        }

        repository.saveAll(valid);
        if (!stale.isEmpty()) {
            repository.deleteAllByIdInBatch(stale);
        }
        duplicateService.refresh();

        List<RejectedEvent> rejected = validated.rejected().stream().map(RejectedEvent::of).toList();
        logRepository.save(new EventImportLog(batch, mode.origin(), inserted, updated, stale.size(),
                rejected.size(), clock.instant()));
        log.info("Import {} ({}): zakres {}..{}, otrzymano {}, nowe {}, zaktualizowane {}, usunięte {}, odrzucone {}",
                source, mode.origin(), batch.from(), batch.to(), batch.events().size(),
                inserted, updated, stale.size(), rejected.size());

        return new ImportResult(source, inserted, updated, stale.size(), rejected);
    }

    /**
     * Wydarzenia źródła trwające w [from 00:00, (to + 1 dzień) 00:00) czasu lokalnego (także wielodniowe
     * zaczęte wcześniej),
     * których nie ma w paczce (ani wśród poprawnych, ani wśród odrzuconych).
     */
    private List<String> findStale(ImportBatch batch, Set<String> validIds, List<Rejected> rejected) {
        Instant from = batch.from().atStartOfDay(zone).toInstant();
        Instant toExclusive = batch.to().plusDays(1).atStartOfDay(zone).toInstant();

        Set<String> inBatch = new HashSet<>(validIds);
        rejected.stream().map(Rejected::id).filter(Objects::nonNull).forEach(inBatch::add);

        return repository.findIdsBySourceOverlapping(batch.source(), from, toExclusive).stream()
                .filter(id -> !inBatch.contains(id))
                .toList();
    }
}
