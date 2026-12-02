package pl.smartapp.backend.participation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * „Wybieram się” – JEDYNY mechanizm zapisu uczestnictwa. Korzystają z niego przycisk na karcie wydarzenia
 * i narzędzia agenta głosowego (add_event_to_my_day / remove_event_from_my_day wołają te same endpointy).
 * Użytkownik zawsze pochodzi z uwierzytelnienia (JWT albo token rozmowy), nigdy z treści żądania.
 */
@Service
public class ParticipationService {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEEE d MMMM, HH:mm", Locale.forLanguageTag("pl"));

    private final UserEventParticipationRepository repository;
    private final EventQueryService events;
    private final ZoneId zone;

    ParticipationService(UserEventParticipationRepository repository, EventQueryService events,
                         @Value("${app.time-zone:Europe/Warsaw}") String zone) {
        this.repository = repository;
        this.events = events;
        this.zone = ZoneId.of(zone);
    }

    /**
     * @param going   stan po operacji
     * @param changed false = nic się nie zmieniło (już było dodane / już było usunięte)
     * @param message zdanie do przeczytania przez agenta (i do komunikatu w UI)
     */
    public record ParticipationResult(String eventId, boolean going, boolean changed, String title, String when,
                                      String message) {
    }

    /** Nieznane wydarzenie = 404 (EventNotFoundException). Duplikat nie jest błędem: changed = false. */
    @Transactional
    public ParticipationResult add(UUID userId, String eventId) {
        EventDto event = events.getById(eventId);
        boolean added = repository.insertIfAbsent(UUID.randomUUID(), userId, event.id()) == 1;
        String title = event.title();
        String message = added
                ? "Dodano „" + title + "” do zakładki Mój dzień."
                : "„" + title + "” już jest w zakładce Mój dzień.";
        return new ParticipationResult(event.id(), true, added, title, when(event), message);
    }

    /** Usunięcie wydarzenia, którego nie było na liście, nie jest błędem: changed = false. */
    @Transactional
    public ParticipationResult remove(UUID userId, String eventId) {
        boolean removed = repository.deleteByUserIdAndEventId(userId, eventId) == 1;
        EventDto event = null;
        try {
            event = events.getById(eventId);
        } catch (RuntimeException ignored) {
            // wydarzenie mogło już zniknąć z bazy - usunięcie i tak się udało
        }
        String title = event == null ? eventId : event.title();
        String message = removed
                ? "Usunięto „" + title + "” z zakładki Mój dzień."
                : "„" + title + "” nie było w zakładce Mój dzień.";
        return new ParticipationResult(eventId, false, removed, title, event == null ? null : when(event), message);
    }

    /** Wydarzenia użytkownika posortowane po dacie i godzinie rozpoczęcia. */
    @Transactional(readOnly = true)
    public List<EventDto> myDay(UUID userId) {
        return events.getByIds(repository.findEventIdsByUserId(userId));
    }

    private String when(EventDto event) {
        String text = WHEN.format(event.start().atZoneSameInstant(zone));
        return Boolean.FALSE.equals(event.timeKnown()) ? text.substring(0, text.lastIndexOf(',')) + ", godzina: brak danych" : text;
    }
}
