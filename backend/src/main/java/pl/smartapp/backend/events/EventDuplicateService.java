package pl.smartapp.backend.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Przelicza oznaczenia duplikatów (kolumna duplicate_of) dla CAŁEJ tabeli events.
 * Wołane na końcu każdego zapisu wydarzeń (EventImportService, EventIngestService), w tej samej transakcji.
 *
 * Dlaczego cała tabela, a nie tylko zakres dat paczki:
 *  - paczka może zapisać wydarzenie spoza swojego zakresu (wystawa trwająca od października),
 *  - wydarzenie mogło zmienić datę - stara grupa duplikatów też musi zostać przeliczona,
 *  - gdy wydarzenie główne zniknie, jego kopie z innych źródeł muszą się znowu pokazać.
 * Przeliczenie od zera nie ma tych przypadków brzegowych. Przy naszej skali (setki-tysiące wydarzeń)
 * to jedno zapytanie i porównania tylko w obrębie dnia. Przy dużo większej bazie można zawęzić do dni,
 * których dotknął import.
 *
 * Zapis: ustawiamy pole na każdej wczytanej encji, a Hibernate (dirty checking) wyśle UPDATE tylko dla
 * wierszy, w których wartość różni się od tej w bazie. Upsert z importu zeruje duplicateOf (scraper go
 * nie wysyła), więc to przeliczenie przywraca oznaczenia, zanim transakcja się zakończy.
 */
@Slf4j
@Service
class EventDuplicateService {

    private final EventRepository repository;
    private final EventDeduplicator deduplicator;

    EventDuplicateService(EventRepository repository, EventDeduplicator deduplicator) {
        this.repository = repository;
        this.deduplicator = deduplicator;
    }

    /** @return liczba wydarzeń oznaczonych jako duplikat (po przeliczeniu). */
    @Transactional(propagation = Propagation.MANDATORY) // tylko jako część zapisu wydarzeń
    public int refresh() {
        // Zapytanie najpierw wypycha (flush) zapisy z tej transakcji, więc widzi właśnie zaimportowaną paczkę.
        List<Event> events = repository.findAll();
        Map<String, String> duplicates = deduplicator.findDuplicates(events);

        for (Event event : events) {
            event.setDuplicateOf(duplicates.get(event.getId())); // null = wydarzenie główne / unikalne
        }
        log.info("Duplikaty: {} z {} wydarzeń ukrytych jako kopie", duplicates.size(), events.size());
        return duplicates.size();
    }
}
