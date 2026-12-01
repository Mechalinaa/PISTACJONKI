package pl.smartapp.backend.agent;

import org.springframework.stereotype.Service;
import pl.smartapp.backend.agent.AgentDtos.AgentEvent;
import pl.smartapp.backend.agent.AgentDtos.EventDetails;
import pl.smartapp.backend.agent.AgentDtos.QueryEcho;
import pl.smartapp.backend.agent.AgentDtos.SearchResponse;
import pl.smartapp.backend.agent.AgentQueryParser.AgentQuery;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Narzędzia agenta głosowego: wyszukiwanie i szczegóły wydarzenia w formie "do przeczytania".
 * Dane bierzemy WYŁĄCZNIE z EventQueryService (ten sam filtr co GET /api/events) i tylko je formatujemy.
 *
 * Okno czasu: pytamy bazę od początku dnia, a dopiero tu odcinamy to, co już minęło.
 * Powód: wydarzenie z samą datą (timeKnown=false, start = 00:00, bez końca) odpadłoby w filtrze
 * "trwa po godzinie from" już o 00:01, choć może się odbyć wieczorem. Takie wydarzenia zostawiamy
 * i mówimy uczciwie "godzina: brak danych".
 */
@Service
class AgentEventService {

    static final String NOTE = "Podawaj tylko to, co jest w polach. Jeśli godzina lub cena to „brak danych”, "
            + "powiedz to wprost i odeślij do linku (url). Jeśli when zaczyna się od „w okresie”, NIE mów, że wydarzenie "
            + "jest dziś – powiedz, że trwa w tym okresie, a konkretne dni są na stronie. "
            + "Nie dopowiadaj szczegółów spoza odpowiedzi.";
    private static final double EARTH_RADIUS_KM = 6371.0;

    private final EventQueryService events;
    private final AgentQueryParser parser;

    AgentEventService(EventQueryService events, AgentQueryParser parser) {
        this.events = events;
        this.parser = parser;
    }

    SearchResponse search(AgentSearchParams params) {
        AgentQuery query = parser.parse(params);
        AgentEventFormatter formatter = new AgentEventFormatter(parser.zone(), parser.today());
        QueryEcho echo = echo(query, formatter);

        if (query.unknownDistrict() != null) {
            String hint = query.didYouMean().isEmpty()
                    ? "Nie znam dzielnicy „" + query.unknownDistrict() + "”. Zapytaj rozmówcę o dzielnicę Gdańska "
                    + "albo szukaj bez district."
                    : "Nie znam dzielnicy „" + query.unknownDistrict() + "”. Zapytaj, czy chodzi o: "
                    + String.join(", ", query.didYouMean()) + " - i wywołaj narzędzie ponownie z poprawną nazwą.";
            return new SearchResponse(echo, 0, 0, List.of(), query.didYouMean(), hint);
        }
        if (!query.from().isBefore(query.to())) {
            return new SearchResponse(echo, 0, 0, List.of(), List.of(),
                    "To okno czasu już minęło. Zaproponuj późniejsze godziny albo inny dzień (date=tomorrow).");
        }

        List<EventDto> found = events.search(toFilter(query)).stream()
                // Zastępstwa "najbliższy inny dzień" z GET /api/events pomijamy: agent odpowiada o oknie,
                // o które pytano, a przy pustym wyniku podpowiada, co poluzować (emptyHint).
                .filter(result -> !result.fallback())
                .map(EventSearchResultDto::event)
                .filter(event -> overlapsWindow(event, query))
                .toList();
        List<Ranked> ranked = found.stream()
                .map(event -> new Ranked(event, distanceKm(query, event), effectiveStart(event, query)))
                .sorted(ORDER)
                .toList();
        List<AgentEvent> result = ranked.stream()
                .limit(query.limit())
                .map(r -> toAgentEvent(r, formatter))
                .toList();
        String note = result.isEmpty() ? emptyHint(query) : NOTE;
        return new SearchResponse(echo, result.size(), found.size(), result, List.of(), note);
    }

    EventDetails details(String id) {
        EventDto event = events.getById(id); // nieznane id -> 404 ProblemDetail (EventNotFoundException)
        AgentEventFormatter formatter = new AgentEventFormatter(parser.zone(), parser.today());
        return new EventDetails(
                event.id(),
                event.title(),
                formatter.when(event),
                !Boolean.FALSE.equals(event.timeKnown()),
                AgentEventFormatter.place(event.venue()),
                event.venue() == null ? null : event.venue().district(),
                AgentEventFormatter.price(event.price()),
                event.price() == null ? null : AgentEventFormatter.blankToNull(event.price().raw()),
                event.category(),
                AgentEventFormatter.indoor(event.indoor()),
                AgentEventFormatter.accessibility(event.accessibility()),
                AgentEventFormatter.registration(event.registrationRequired()),
                AgentEventFormatter.audience(event.audience()),
                AgentEventFormatter.languages(event.languages()),
                AgentEventFormatter.blankToNull(event.organizer()),
                AgentEventFormatter.shortDescription(event.description()),
                AgentEventFormatter.blankToNull(event.bookingUrl()),
                event.url(),
                event.source() == null ? null : event.source().name(),
                NOTE);
    }

    // ---------------------------------------------------------------- filtr i okno

    private static EventFilter toFilter(AgentQuery q) {
        ZonedDateTime dayStart = q.date().atStartOfDay(q.from().getZone());
        return new EventFilter(
                dayStart.toOffsetDateTime(),
                q.to().toOffsetDateTime(),
                q.categories().isEmpty() ? null : q.categories(),
                q.maxPrice(),
                null, // includeUnknownPrice: domyślnie true - nieznana cena wraca jako "brak danych o cenie"
                q.free(),
                q.start() == null ? null : q.start().lat(),
                q.start() == null ? null : q.start().lng(),
                q.start() == null ? null : q.radiusKm(),
                q.indoor(),
                q.audience().isEmpty() ? null : q.audience(),
                q.lang().isEmpty() ? null : q.lang(),
                null, // tags
                null, // timeKnown - wydarzenia bez godziny też pokazujemy (z "godzina: brak danych")
                // Okno i ranking liczymy sami po pobraniu, więc bierzemy maksymalną pulę, a przycinamy do limit później.
                EventFilter.MAX_LIMIT);
    }

    /**
     * Ze znaną godziną: trwa jeszcze po "from" (bez końca - zaczyna się od "from") i zaczyna przed "to".
     * Bez godziny (timeKnown=false): wystarczy, że obejmuje ten dzień - godziny nie znamy, więc jej nie oceniamy.
     */
    static boolean overlapsWindow(EventDto event, AgentQuery q) {
        Instant from = q.from().toInstant();
        Instant to = q.to().toInstant();
        Instant start = event.start().toInstant();
        if (Boolean.FALSE.equals(event.timeKnown())) {
            LocalDate startDate = event.start().atZoneSameInstant(q.from().getZone()).toLocalDate();
            LocalDate endDate = event.end() == null ? startDate
                    : event.end().atZoneSameInstant(q.from().getZone()).toLocalDate();
            return !startDate.isAfter(q.date()) && !endDate.isBefore(q.date());
        }
        boolean stillOn = event.end() != null ? event.end().toInstant().isAfter(from) : !start.isBefore(from);
        return stillOn && start.isBefore(to);
    }

    // ---------------------------------------------------------------- sortowanie

    private record Ranked(EventDto event, Double distanceKm, Instant effectiveStart) {
    }

    /**
     * Prosta reguła sortowania (łatwa do wytłumaczenia jury):
     *  1. najpierw wydarzenia ze znaną godziną, potem te z "godzina: brak danych";
     *  2. po pełnej godzinie rozpoczęcia (trwające już wydarzenie liczy się jako "teraz");
     *  3. w tej samej godzinie - bliżej punktu startu wygrywa (bez punktu startu ten krok nic nie zmienia);
     *  4. dokładny start, potem id - żeby kolejność była zawsze ta sama.
     */
    private static final Comparator<Ranked> ORDER = Comparator
            .comparing((Ranked r) -> Boolean.FALSE.equals(r.event().timeKnown()))
            .thenComparing(r -> r.effectiveStart().truncatedTo(ChronoUnit.HOURS))
            .thenComparing(Ranked::distanceKm, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Ranked::effectiveStart)
            .thenComparing(r -> r.event().id());

    private static Instant effectiveStart(EventDto event, AgentQuery q) {
        Instant start = event.start().toInstant();
        Instant from = q.from().toInstant();
        return start.isBefore(from) ? from : start;
    }

    /** Odległość po sferze (haversine) od punktu startu, zaokrąglona do 0,1 km. Brak punktu lub współrzędnych -> null. */
    static Double distanceKm(AgentQuery q, EventDto event) {
        if (q.start() == null || event.venue() == null || event.venue().lat() == null || event.venue().lng() == null) {
            return null;
        }
        double lat1 = Math.toRadians(q.start().lat());
        double lat2 = Math.toRadians(event.venue().lat());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(event.venue().lng() - q.start().lng());
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double km = 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(a)));
        return Math.round(km * 10) / 10.0;
    }

    // ---------------------------------------------------------------- formatowanie odpowiedzi

    private static AgentEvent toAgentEvent(Ranked r, AgentEventFormatter formatter) {
        EventDto e = r.event();
        return new AgentEvent(
                e.id(),
                e.title(),
                formatter.when(e),
                !Boolean.FALSE.equals(e.timeKnown()),
                AgentEventFormatter.place(e.venue()),
                e.venue() == null ? null : e.venue().district(),
                r.distanceKm(),
                AgentEventFormatter.price(e.price()),
                e.category(),
                AgentEventFormatter.indoor(e.indoor()),
                AgentEventFormatter.accessibility(e.accessibility()),
                AgentEventFormatter.registration(e.registrationRequired()),
                AgentEventFormatter.blankToNull(e.bookingUrl()),
                e.url());
    }

    private static QueryEcho echo(AgentQuery q, AgentEventFormatter formatter) {
        String to = q.to().toLocalDate().isAfter(q.date()) ? "24:00" : AgentEventFormatter.hour(q.to());
        return new QueryEcho(
                q.date().toString(),
                formatter.dayAndDate(q.date()),
                AgentEventFormatter.hour(q.from()),
                to,
                q.start() == null ? null : q.start().label(),
                q.radiusKm(),
                q.categories().stream().map(EventCategory::value).toList(),
                q.maxPrice(),
                q.free(),
                q.indoor(),
                q.audience().isEmpty() ? null
                        : String.join(",", q.audience().stream().map(EventFilter.AudienceGroup::value).toList()),
                q.lang());
    }

    /** Pusta lista: podpowiadamy, CO poluzować - nie wymyślamy zastępczych wydarzeń. */
    static String emptyHint(AgentQuery q) {
        List<String> tips = new ArrayList<>();
        if (q.start() != null) {
            double bigger = Math.min(AgentQueryParser.MAX_RADIUS_KM, Math.max(10, q.radiusKm() * 2));
            tips.add("większy promień (radiusKm=" + (int) bigger + ")");
        }
        if (!q.categories().isEmpty()) {
            tips.add("bez categories");
        }
        if (q.free() != null || q.maxPrice() != null) {
            tips.add("bez filtra ceny");
        }
        if (q.indoor() != null) {
            tips.add("bez indoor");
        }
        if (!q.audience().isEmpty()) {
            tips.add("bez audience");
        }
        if (!q.lang().isEmpty()) {
            tips.add("bez lang");
        }
        tips.add("szersze godziny albo inny dzień (np. date=tomorrow)");
        String where = q.start() == null ? "" : " w promieniu " + formatKm(q.radiusKm()) + " km od: " + q.start().label();
        return "Brak wyników" + where + ". Spróbuj: " + String.join(", ", tips)
                + ". Nie proponuj wydarzeń spoza wyników narzędzia.";
    }

    private static String formatKm(double km) {
        return km == Math.rint(km) ? Integer.toString((int) km) : Double.toString(km).replace('.', ',');
    }
}
