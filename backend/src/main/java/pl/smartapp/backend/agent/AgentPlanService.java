package pl.smartapp.backend.agent;

import org.springframework.stereotype.Service;
import pl.smartapp.backend.agent.AgentPlanDtos.Item;
import pl.smartapp.backend.agent.AgentPlanDtos.NextParams;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.planner.MapPayload;
import pl.smartapp.backend.planner.PlanItem;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanRequest;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.planner.PlanResponse;
import pl.smartapp.backend.planner.PlanResponse.Alternative;
import pl.smartapp.backend.planner.PlanResponse.Replacement;
import pl.smartapp.backend.planner.PlanService;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Narzędzie make_plan: płaskie parametry od modelu -> PlanService (ten sam planner co POST /api/plans) -> krótkie teksty.
 *
 * Parsowanie dnia, godzin i liczb jak w search_events (AgentQueryParser), więc model używa tych samych wartości
 * ("tomorrow", "sobota", "18:30"). Nieznana dzielnica nie jest błędem: zwracamy didYouMean, agent dopytuje.
 * Teksty powstają wyłącznie z odpowiedzi planu - agent ma je czytać, nie uzupełniać.
 */
@Service
class AgentPlanService {

    static final String NOTE = "Czytaj spoken, items i planB tak, jak są. Nie dopowiadaj niczego spoza odpowiedzi "
            + "(godzin, cen, udogodnień, lokali na posiłek). Czasy dojazdu to szacunki. Zmiana planu: wywołaj make_plan "
            + "ponownie z nextParams i command (np. bliżej, bez wieczoru, za darmo, pod dachem, zamień <id>).";
    static final LocalTime DEFAULT_END = LocalTime.of(22, 0);
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_SPOKEN_EVENTS = 4;

    private final PlanService planService;
    private final AgentQueryParser parser;
    private final DistrictResolver districts;
    private final Clock clock;

    AgentPlanService(PlanService planService, AgentQueryParser parser, DistrictResolver districts, Clock clock) {
        this.planService = planService;
        this.parser = parser;
        this.districts = districts;
        this.clock = clock;
    }

    AgentPlanDtos.PlanResponse plan(AgentPlanParams p) {
        ZoneId zone = parser.zone();
        LocalDate today = parser.today();
        LocalDate date = parser.parseDate(p.date(), today);
        AgentEventFormatter formatter = new AgentEventFormatter(zone, today);

        // ---- punkt startu ----
        Double lat = AgentQueryParser.parseDouble("lat", p.lat(), -90, 90);
        Double lng = AgentQueryParser.parseDouble("lng", p.lng(), -180, 180);
        if ((lat == null) != (lng == null)) {
            throw invalid("lat i lng trzeba podać razem (albo zamiast nich district).");
        }
        String district = blankToNull(p.district());
        StartPoint start = null;
        if (lat != null) {
            start = new StartPoint(district, lat, lng);
        } else if (district != null) {
            DistrictResolver.Resolution resolution = districts.resolve(district);
            if (resolution instanceof DistrictResolver.NoMatch noMatch) {
                return unknownDistrict(district, noMatch.suggestions());
            }
            DistrictResolver.Match match = (DistrictResolver.Match) resolution;
            start = new StartPoint(match.label(), match.lat(), match.lng());
        }

        // ---- okno czasu: data + godziny z zegarka w strefie Polski ----
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
        int toMinutes = blankToNull(p.toHour()) == null ? DEFAULT_END.toSecondOfDay() / 60 : AgentQueryParser.parseHour("toHour", p.toHour());
        ZonedDateTime to = atWallClock(date, toMinutes, zone);
        ZonedDateTime from = null; // null = planner: dziś od teraz, inny dzień od 10:00
        if (blankToNull(p.fromHour()) != null) {
            from = atWallClock(date, AgentQueryParser.parseHour("fromHour", p.fromHour()), zone);
            if (date.equals(today) && from.isBefore(now)) {
                from = null; // dziś nie planujemy w przeszłości - od teraz
            }
        }
        if (date.equals(today) && !now.plusMinutes(30).isBefore(to)) {
            throw invalid("Na dziś do " + HOUR.format(to) + " zostało za mało czasu na plan. Zaproponuj późniejszą "
                    + "godzinę końca (toHour) albo inny dzień (date=tomorrow).");
        }

        PlanRequest request = new PlanRequest(start,
                from == null ? null : from.toOffsetDateTime(), to.toOffsetDateTime(),
                AgentQueryParser.parseDecimal("budget", p.budget()),
                list(p.interests()), list(p.needs()),
                AgentQueryParser.parseDouble("maxDistanceKm", p.maxDistanceKm(), 0.5, 50),
                list(p.excludeEventIds()), list(p.lang()), blankToNull(p.audience()),
                AgentQueryParser.parseBoolean("indoor", p.indoor()),
                parseMaxEvents(p.maxEvents()));

        String command = blankToNull(p.command());
        PlanResponse plan = command == null ? planService.plan(request) : planService.adjust(request, command);
        return format(plan, formatter, lat != null);
    }

    // ================================================================ odpowiedź

    private AgentPlanDtos.PlanResponse format(PlanResponse plan, AgentEventFormatter formatter, boolean withCoordinates) {
        PlanRequest request = plan.request();
        ZonedDateTime from = request.from().atZoneSameInstant(parser.zone());
        List<Item> items = items(plan.items());
        List<EventItem> events = plan.items().stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();

        List<String> spoken = new ArrayList<>();
        if (events.isEmpty()) {
            spoken.add(plan.message());
        } else {
            String startText = request.start() == null ? "" : ", start: " + request.start().district();
            spoken.add("Plan na " + formatter.dayAndDate(from.toLocalDate()) + startText + " – "
                    + events.size() + " " + eventsWord(events.size()) + ".");
            spoken.add(sequence(events));
            boolean meal = plan.items().stream().anyMatch(i -> i instanceof BreakItem b && b.reason().contains("posiłek"));
            boolean rain = plan.planB() != null && plan.planB().rainVariant() != null
                    && !plan.planB().rainVariant().items().isEmpty();
            spoken.add((meal ? "Między punktami jest przerwa na posiłek. " : "")
                    + (rain ? "Prognoza zapowiada możliwy deszcz – mam też wariant pod dachem. " : "")
                    + "Czasy dojazdu są szacunkowe, a szczegóły i linki są przy każdym punkcie.");
        }

        List<String> adjustments = plan.adjustments().stream()
                .filter(a -> a.eventId() == null).map(PlanResponse.Adjustment::command).toList();
        return new AgentPlanDtos.PlanResponse(String.join(" ", spoken), items, planB(plan), weather(plan),
                adjustments, MapPayload.from(plan), nextParams(request, withCoordinates), List.of(), NOTE);
    }

    /** "Najpierw o 12:30 „A” (Miejsce, bezpłatne), potem o 15:00 „B” (...), na koniec o 18:00 „C” (...)." */
    private static String sequence(List<EventItem> events) {
        List<String> parts = new ArrayList<>();
        int shown = Math.min(events.size(), MAX_SPOKEN_EVENTS);
        for (int i = 0; i < shown; i++) {
            EventItem e = events.get(i);
            String prefix = i == 0 ? (shown == 1 ? "O " : "Najpierw o ") : (i == shown - 1 ? "na koniec o " : "potem o ");
            parts.add(prefix + HOUR.format(e.start()) + " „" + e.title() + "” (" + e.venue().name() + ", " + e.price().text() + ")");
        }
        return String.join(", ", parts) + ".";
    }

    private List<Item> items(List<PlanItem> planItems) {
        List<Item> result = new ArrayList<>();
        TravelItem pendingTravel = null;
        for (PlanItem item : planItems) {
            switch (item) {
                case TravelItem travel -> pendingTravel = travel;
                case BreakItem pause -> result.add(new Item("break", time(pause.start(), pause.end()), null,
                        pause.reason(), null, null, null, null, null, null, null));
                case EventItem e -> {
                    String travel = pendingTravel == null ? null
                            : "ok. " + pendingTravel.minutes() + " min " + modeText(pendingTravel) + " (szacunek)";
                    String notes = e.warnings().isEmpty() ? null : String.join("; ", e.warnings());
                    result.add(new Item("event", time(e.start(), e.end()) + (e.endEstimated() ? " (koniec szacunkowy)" : ""),
                            e.eventId(), e.title(), AgentEventFormatter.place(toVenue(e)), e.price().text(), travel,
                            pendingTravel == null ? null : pendingTravel.minutes(), notes, e.url(), e.bookingUrl()));
                    pendingTravel = null;
                }
            }
        }
        return List.copyOf(result);
    }

    private static String planB(PlanResponse plan) {
        if (plan.planB() == null) {
            return null;
        }
        PlanResponse.RainVariant rain = plan.planB().rainVariant();
        if (rain != null) {
            List<String> titles = rain.items().stream().filter(EventItem.class::isInstance)
                    .map(i -> HOUR.format(i.start()) + " „" + ((EventItem) i).title() + "”").toList();
            if (titles.isEmpty()) {
                return rain.reason();
            }
            return "Na deszcz: " + String.join(", ", titles)
                    + (rain.indoorConfirmed() ? " (pod dachem wg źródła)." : " (brak danych, czy pod dachem).");
        }
        List<Replacement> replacements = plan.planB().replacements();
        if (replacements.isEmpty()) {
            return "W tym oknie nie ma zamienników, które zmieszczą się w planie.";
        }
        Replacement first = replacements.getFirst();
        Alternative alt = first.alternatives().getFirst();
        String forTitle = plan.items().stream().filter(i -> i instanceof EventItem e && e.eventId().equals(first.forEventId()))
                .map(i -> ((EventItem) i).title()).findFirst().orElse(first.forEventId());
        return "Gdyby coś odpadło, są zamienniki, np. zamiast „" + forTitle + "” o " + HOUR.format(alt.start())
                + " „" + alt.title() + "” (" + alt.price() + ").";
    }

    private static String weather(PlanResponse plan) {
        if (plan.weather() == null) {
            return "Prognozy pogody na ten termin nie mam – nie mów nic o pogodzie, najwyżej zapytaj, czy woli coś pod dachem.";
        }
        return plan.weather().summary();
    }

    private NextParams nextParams(PlanRequest r, boolean withCoordinates) {
        ZonedDateTime from = r.from().atZoneSameInstant(parser.zone());
        ZonedDateTime to = r.to().atZoneSameInstant(parser.zone());
        String toHour = to.toLocalDate().isAfter(from.toLocalDate()) ? "24" : HOUR.format(to);
        return new NextParams(
                r.start() == null ? null : r.start().district(),
                withCoordinates && r.start() != null ? r.start().lat() : null,
                withCoordinates && r.start() != null ? r.start().lng() : null,
                from.toLocalDate().toString(), HOUR.format(from), toHour, r.budget(),
                joined(r.interests()), joined(r.needs()), joined(r.excludeEventIds()),
                r.maxDistanceKm(), r.maxEvents(), r.indoorOnly(), joined(r.lang()), r.audience());
    }

    private AgentPlanDtos.PlanResponse unknownDistrict(String district, List<String> suggestions) {
        String spoken = suggestions.isEmpty()
                ? "Nie znam dzielnicy „" + district + "”. Zapytaj rozmówcę o dzielnicę Gdańska albo ułóż plan bez district."
                : "Nie znam dzielnicy „" + district + "”. Zapytaj, czy chodzi o: " + String.join(", ", suggestions)
                + " – i wywołaj make_plan ponownie z poprawną nazwą.";
        return new AgentPlanDtos.PlanResponse(spoken, List.of(), null, null, List.of(), null, null, suggestions, NOTE);
    }

    // ================================================================ pomocnicze

    /** Tekst po przecinku albo tablica JSON -> lista; null/pusty -> pusta lista. */
    static List<String> list(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode element : node) {
                values.add(element.asString());
            }
        } else {
            for (String part : node.asString().split("[,;]")) {
                values.add(part);
            }
        }
        return values.stream().map(String::trim).filter(v -> !v.isEmpty()).toList();
    }

    private static Integer parseMaxEvents(String value) {
        if (blankToNull(value) == null) {
            return null;
        }
        if (!value.trim().matches("\\d{1,2}")) {
            throw invalid("maxEvents musi być liczbą 1-" + PlanRequest.MAX_EVENTS + ".");
        }
        return Math.max(1, Math.min(PlanRequest.MAX_EVENTS, Integer.parseInt(value.trim())));
    }

    private static ZonedDateTime atWallClock(LocalDate date, int minutesOfDay, ZoneId zone) {
        if (minutesOfDay >= 24 * 60) {
            return date.plusDays(1).atStartOfDay(zone);
        }
        return date.atTime(LocalTime.of(minutesOfDay / 60, minutesOfDay % 60)).atZone(zone);
    }

    private static String time(OffsetDateTime start, OffsetDateTime end) {
        return HOUR.format(start) + "–" + HOUR.format(end);
    }

    private static String modeText(TravelItem travel) {
        return travel.mode().spoken();
    }

    private static pl.smartapp.backend.events.dto.EventDto.VenueDto toVenue(EventItem e) {
        return new pl.smartapp.backend.events.dto.EventDto.VenueDto(e.venue().name(), e.venue().address(),
                e.venue().district(), e.venue().lat(), e.venue().lng());
    }

    private static String eventsWord(int n) {
        if (n == 1) {
            return "punkt";
        }
        int last = n % 10;
        int lastTwo = n % 100;
        return last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14) ? "punkty" : "punktów";
    }

    private static String joined(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(",", values);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException invalid(String detail) {
        return ApiException.badRequest("INVALID_PARAMETER", detail);
    }
}
