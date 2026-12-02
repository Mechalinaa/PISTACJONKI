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
import pl.smartapp.backend.planner.TravelEstimator;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Narzędzie make_plan: płaskie parametry od modelu -> PlanService (ten sam planner co POST /api/plans) -> krótkie teksty.
 *
 * Parsowanie dnia, godzin i liczb jak w search_events (AgentQueryParser), więc model używa tych samych wartości
 * ("tomorrow", "sobota", "18:30"). Nieznana dzielnica nie jest błędem: zwracamy didYouMean, agent dopytuje.
 * Teksty powstają wyłącznie z odpowiedzi planu - agent ma je czytać, nie uzupełniać.
 *
 * replyLang (pl | en | uk) zmienia tylko NASZE teksty (AgentText); tytuły i nazwy miejsc zostają w oryginale.
 * Dla PL odpowiedź jest co do znaku taka jak wcześniej.
 */
@Service
class AgentPlanService {

    static final LocalTime DEFAULT_END = LocalTime.of(22, 0);
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_SPOKEN_EVENTS = 4;
    private static final Pattern NEAREST_DAY = Pattern.compile("Najbliższy dzień z wydarzeniami w bazie: (\\d{4}-\\d{2}-\\d{2})\\.");

    private static final List<AgentText> BREAKS = List.of(AgentText.BREAK_MEAL, AgentText.BREAK_REST, AgentText.BREAK_FREE);
    private static final List<AgentText> WARNINGS = Arrays.stream(AgentText.values())
            .filter(key -> key.name().startsWith("WARN_")).toList();
    private static final List<AgentText> RAIN_REASONS = List.of(
            AgentText.RAIN_REASON_STRICT, AgentText.RAIN_REASON_NONE, AgentText.RAIN_REASON_RELAXED);
    private static final List<AgentText> WEATHER_PHRASES = List.of(
            AgentText.W_PREFIX, AgentText.W_NO_PRECIPITATION_DATA, AgentText.W_CHANCE, AgentText.W_DRY, AgentText.W_AMOUNT,
            AgentText.W_MM_PER_HOUR, AgentText.W_TEMPERATURE_ABOUT, AgentText.W_TEMPERATURE);
    /** Powody odrzuceń z PlanStats.rejected (EventScorer.REASONS) -> podpowiedź przy pustym planie. */
    private static final Map<String, AgentText> HINTS = Map.of(
            "noCoordinates", AgentText.HINT_NO_COORDINATES, "unknownTime", AgentText.HINT_UNKNOWN_TIME,
            "outsideWindow", AgentText.HINT_OUTSIDE_WINDOW, "tooFar", AgentText.HINT_TOO_FAR,
            "overBudget", AgentText.HINT_OVER_BUDGET, "unknownPrice", AgentText.HINT_UNKNOWN_PRICE,
            "needsNotMet", AgentText.HINT_NEEDS_NOT_MET, "notIndoor", AgentText.HINT_NOT_INDOOR,
            "excluded", AgentText.HINT_EXCLUDED, "online", AgentText.HINT_ONLINE);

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

    /** Błędy 400 (polskie zdania parserów) wracają w języku replyLang - patrz AgentErrors. */
    AgentPlanDtos.PlanResponse plan(AgentPlanParams p) {
        ReplyLang lang = ReplyLang.parse(p.replyLang());
        return AgentErrors.localized(lang, () -> plan(p, lang));
    }

    private AgentPlanDtos.PlanResponse plan(AgentPlanParams p, ReplyLang lang) {
        return compute(p, lang, null, null).formatted();
    }

    /**
     * Wynik obliczenia: surowa odpowiedź plannera (null = nieznana dzielnica, planu nie ma) i teksty dla agenta.
     */
    record Computed(PlanResponse raw, AgentPlanDtos.PlanResponse formatted) {
    }

    /**
     * Plan dla zalogowanego użytkownika (generate_day_plan): ten sam parser i planner co make_plan,
     * a dodatkowo profil własny (zainteresowania, potrzeby, budżet) scalony jak w POST /api/plans z profileIds.
     * Błędy 400 wracają w języku replyLang.
     */
    Computed computeForProfile(AgentPlanParams p, UUID userId, UUID selfProfileId) {
        ReplyLang lang = ReplyLang.parse(p.replyLang());
        return AgentErrors.localized(lang, () -> compute(p, lang, userId, selfProfileId));
    }

    private Computed compute(AgentPlanParams p, ReplyLang lang, UUID userId, UUID selfProfileId) {
        ZoneId zone = parser.zone();
        LocalDate today = parser.today();
        LocalDate date = parser.parseDate(p.date(), today);
        AgentEventFormatter formatter = new AgentEventFormatter(zone, today, lang);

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
                return new Computed(null, unknownDistrict(district, noMatch.suggestions(), formatter));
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
        if (selfProfileId != null) {
            request = new PlanRequest(request.start(), request.from(), request.to(), request.budget(),
                    request.interests(), request.needs(), request.maxDistanceKm(), request.excludeEventIds(),
                    request.lang(), request.audience(), request.indoorOnly(), request.maxEvents(),
                    List.of(selfProfileId), null);
        }

        // Polecenie może przyjść po angielsku albo ukraińsku - planner zna polskie (i część angielskich).
        String command = AgentCommands.toPolish(blankToNull(p.command()));
        PlanResponse plan = command == null ? planService.plan(request, userId) : planService.adjust(request, command, userId);
        return new Computed(plan, format(plan, formatter, lat != null));
    }

    // ================================================================ odpowiedź

    private AgentPlanDtos.PlanResponse format(PlanResponse plan, AgentEventFormatter formatter, boolean withCoordinates) {
        ReplyLang lang = formatter.lang();
        PlanRequest request = plan.request();
        ZonedDateTime from = request.from().atZoneSameInstant(parser.zone());
        List<Item> items = items(plan.items(), formatter);
        List<EventItem> events = plan.items().stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();

        List<String> spoken = new ArrayList<>();
        if (events.isEmpty()) {
            spoken.add(lang == ReplyLang.PL ? plan.message() : emptyPlanMessage(plan, formatter));
        } else {
            String startText = request.start() == null ? "" : formatter.text(AgentText.PLAN_START, request.start().district());
            spoken.add(formatter.text(AgentText.PLAN_INTRO, formatter.dayAndDate(from.toLocalDate(), true), startText,
                    events.size(), AgentText.plural(lang, events.size(), AgentText.POINTS_ONE, AgentText.POINTS_FEW,
                            AgentText.POINTS_MANY)));
            spoken.add(sequence(events, formatter));
            boolean meal = plan.items().stream().anyMatch(i -> i instanceof BreakItem b && b.reason().contains("posiłek"));
            boolean rain = plan.planB() != null && plan.planB().rainVariant() != null
                    && !plan.planB().rainVariant().items().isEmpty();
            spoken.add((meal ? formatter.text(AgentText.SPOKEN_MEAL) : "")
                    + (rain ? formatter.text(AgentText.SPOKEN_RAIN) : "")
                    + formatter.text(AgentText.SPOKEN_CLOSING));
        }

        List<String> adjustments = plan.adjustments().stream()
                .filter(a -> a.eventId() == null).map(a -> AgentText.command(a.command(), lang)).toList();
        return new AgentPlanDtos.PlanResponse(String.join(" ", spoken), items, planB(plan, formatter), weather(plan, formatter),
                adjustments, MapPayload.from(plan), nextParams(request, withCoordinates, lang), List.of(),
                formatter.text(AgentText.NOTE_PLAN));
    }

    /** "Najpierw o 12:30 „A” (Miejsce, bezpłatne), potem o 15:00 „B” (...), na koniec o 18:00 „C” (...)." */
    private static String sequence(List<EventItem> events, AgentEventFormatter f) {
        List<String> parts = new ArrayList<>();
        int shown = Math.min(events.size(), MAX_SPOKEN_EVENTS);
        for (int i = 0; i < shown; i++) {
            EventItem e = events.get(i);
            AgentText prefix = i == 0 ? (shown == 1 ? AgentText.SEQ_SINGLE : AgentText.SEQ_FIRST)
                    : (i == shown - 1 ? AgentText.SEQ_LAST : AgentText.SEQ_NEXT);
            parts.add(f.text(AgentText.SEQ_ITEM, f.text(prefix, HOUR.format(e.start())), f.text(AgentText.QUOTED, e.title()),
                    e.venue().name(), price(e.price(), f)));
        }
        return String.join(", ", parts) + ".";
    }

    private List<Item> items(List<PlanItem> planItems, AgentEventFormatter f) {
        List<Item> result = new ArrayList<>();
        TravelItem pendingTravel = null;
        for (PlanItem item : planItems) {
            switch (item) {
                case TravelItem travel -> pendingTravel = travel;
                case BreakItem pause -> result.add(new Item("break", time(pause.start(), pause.end()), null,
                        AgentText.translate(pause.reason(), f.lang(), BREAKS), null, null, null, null, null, null, null));
                case EventItem e -> {
                    String travel = pendingTravel == null ? null
                            : f.text(AgentText.TRAVEL, AgentText.minutes(f.lang(), pendingTravel.minutes()), modeText(pendingTravel, f));
                    String notes = e.warnings().isEmpty() ? null : String.join("; ", e.warnings().stream()
                            .map(w -> AgentText.translate(w, f.lang(), WARNINGS)).toList());
                    result.add(new Item("event", time(e.start(), e.end()) + (e.endEstimated() ? f.text(AgentText.END_ESTIMATED) : ""),
                            e.eventId(), e.title(), f.place(toVenue(e)), price(e.price(), f), travel,
                            pendingTravel == null ? null : pendingTravel.minutes(), notes, e.url(), e.bookingUrl()));
                    pendingTravel = null;
                }
            }
        }
        return List.copyOf(result);
    }

    /** PL: tekst plannera co do znaku; EN/UK: z tych samych pól (min/max/isFree) w języku rozmówcy. */
    private static String price(PlanItem.PriceInfo price, AgentEventFormatter f) {
        return f.lang() == ReplyLang.PL ? price.text() : f.price(price.min(), price.max(), price.isFree());
    }

    private static String planB(PlanResponse plan, AgentEventFormatter f) {
        if (plan.planB() == null) {
            return null;
        }
        PlanResponse.RainVariant rain = plan.planB().rainVariant();
        if (rain != null) {
            List<String> titles = rain.items().stream().filter(EventItem.class::isInstance)
                    .map(i -> HOUR.format(i.start()) + " " + f.text(AgentText.QUOTED, ((EventItem) i).title())).toList();
            if (titles.isEmpty()) {
                return AgentText.translate(rain.reason(), f.lang(), RAIN_REASONS);
            }
            return f.text(AgentText.RAIN_LIST, String.join(", ", titles),
                    f.text(rain.indoorConfirmed() ? AgentText.RAIN_INDOOR_CONFIRMED : AgentText.RAIN_INDOOR_UNKNOWN));
        }
        List<Replacement> replacements = plan.planB().replacements();
        if (replacements.isEmpty()) {
            return f.text(AgentText.NO_REPLACEMENTS);
        }
        Replacement first = replacements.getFirst();
        Alternative alt = first.alternatives().getFirst();
        String forTitle = plan.items().stream().filter(i -> i instanceof EventItem e && e.eventId().equals(first.forEventId()))
                .map(i -> ((EventItem) i).title()).findFirst().orElse(first.forEventId());
        return f.text(AgentText.REPLACEMENT, f.text(AgentText.QUOTED, forTitle), HOUR.format(alt.start()),
                f.text(AgentText.QUOTED, alt.title()), f.priceText(alt.price()));
    }

    private static String weather(PlanResponse plan, AgentEventFormatter f) {
        if (plan.weather() == null) {
            return f.text(AgentText.NO_WEATHER);
        }
        return weatherSummary(plan.weather().summary(), f);
    }

    /**
     * Zdanie z WeatherAssessor ("Prognoza Open-Meteo na 12:00–20:00: szansa opadów do 60%, temperatura 3–5°C.")
     * składa się wyłącznie z naszych fraz i liczb - podmieniamy frazy, liczby zostają.
     */
    static String weatherSummary(String summary, AgentEventFormatter f) {
        if (summary == null || f.lang() == ReplyLang.PL) {
            return summary;
        }
        String text = summary;
        for (AgentText phrase : WEATHER_PHRASES) {
            text = text.replace(phrase.pl(), f.text(phrase));
        }
        return f.lang() == ReplyLang.EN ? text.replaceAll("(\\d),(\\d)", "$1.$2") : text;
    }

    /**
     * Pusty plan po angielsku/ukraińsku: te same informacje co polskie zdanie plannera (DayPlanner.message),
     * złożone z plan.stats - do 3 najczęstszych powodów odrzucenia, najpierw "pasują, ale się nie mieszczą".
     */
    private static String emptyPlanMessage(PlanResponse plan, AgentEventFormatter f) {
        PlanResponse.PlanStats stats = plan.stats();
        String text;
        if (stats == null || stats.candidates() == 0) {
            text = f.text(AgentText.PLAN_EMPTY_NO_EVENTS);
        } else {
            List<String> hints = stats.rejected().entrySet().stream()
                    .filter(entry -> HINTS.containsKey(entry.getKey()))
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .limit(3)
                    .map(entry -> f.text(HINTS.get(entry.getKey()), AgentText.events(f.lang(), entry.getValue())))
                    .collect(Collectors.toCollection(ArrayList::new));
            if (stats.eligible() > 0) {
                hints.addFirst(f.text(AgentText.HINT_ELIGIBLE, AgentText.events(f.lang(), stats.eligible())));
            }
            text = f.text(AgentText.PLAN_EMPTY, String.join(" ", hints)).trim();
        }
        Matcher nearest = plan.message() == null ? null : NEAREST_DAY.matcher(plan.message());
        if (nearest != null && nearest.find()) {
            text += f.text(AgentText.NEAREST_DAY, f.dayAndDate(LocalDate.parse(nearest.group(1))));
        }
        return text;
    }

    private NextParams nextParams(PlanRequest r, boolean withCoordinates, ReplyLang lang) {
        ZonedDateTime from = r.from().atZoneSameInstant(parser.zone());
        ZonedDateTime to = r.to().atZoneSameInstant(parser.zone());
        String toHour = to.toLocalDate().isAfter(from.toLocalDate()) ? "24" : HOUR.format(to);
        return new NextParams(
                r.start() == null ? null : r.start().district(),
                withCoordinates && r.start() != null ? r.start().lat() : null,
                withCoordinates && r.start() != null ? r.start().lng() : null,
                from.toLocalDate().toString(), HOUR.format(from), toHour, r.budget(),
                joined(r.interests()), joined(r.needs()), joined(r.excludeEventIds()),
                r.maxDistanceKm(), r.maxEvents(), r.indoorOnly(), joined(r.lang()), r.audience(), lang.code());
    }

    private AgentPlanDtos.PlanResponse unknownDistrict(String district, List<String> suggestions, AgentEventFormatter f) {
        String spoken = suggestions.isEmpty()
                ? f.text(AgentText.UNKNOWN_DISTRICT_PLAN, district)
                : f.text(AgentText.UNKNOWN_DISTRICT_PLAN_HINT, district, String.join(", ", suggestions));
        return new AgentPlanDtos.PlanResponse(spoken, List.of(), null, null, List.of(), null, null, suggestions,
                f.text(AgentText.NOTE_PLAN));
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

    /** PL = TravelEstimator.Mode.spoken() ("pieszo" / "komunikacją"). */
    private static String modeText(TravelItem travel, AgentEventFormatter f) {
        return f.text(travel.mode() == TravelEstimator.Mode.WALK ? AgentText.MODE_WALK : AgentText.MODE_TRANSIT);
    }

    private static pl.smartapp.backend.events.dto.EventDto.VenueDto toVenue(EventItem e) {
        return new pl.smartapp.backend.events.dto.EventDto.VenueDto(e.venue().name(), e.venue().address(),
                e.venue().district(), e.venue().lat(), e.venue().lng());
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
