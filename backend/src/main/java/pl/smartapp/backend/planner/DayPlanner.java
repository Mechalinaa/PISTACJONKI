package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.DayPlan.ScheduledEvent;
import pl.smartapp.backend.planner.EventScorer.Candidate;
import pl.smartapp.backend.planner.EventScorer.Evaluation;
import pl.smartapp.backend.planner.EventScorer.IndoorMode;
import pl.smartapp.backend.planner.EventScorer.Rejected;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.PriceInfo;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanItem.VenueInfo;
import pl.smartapp.backend.planner.PlanResponse.Alternative;
import pl.smartapp.backend.planner.PlanResponse.PlanB;
import pl.smartapp.backend.planner.PlanResponse.PlanStats;
import pl.smartapp.backend.planner.PlanResponse.RainVariant;
import pl.smartapp.backend.planner.PlanResponse.Replacement;
import pl.smartapp.backend.planner.TravelEstimator.Travel;
import pl.smartapp.backend.weather.WeatherInfo;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Układa plan dnia z listy wydarzeń. Czysta Java (bez Springa i bazy) - dostaje kandydatów, parametry i pogodę.
 *
 * Algorytm (deterministyczny):
 *  1. EventScorer odrzuca wydarzenia, które wprost kłócą się z wymaganiami, i ocenia resztę.
 *  2. Każdy kandydat to "slot" w czasie; wydarzenie elastyczne (np. wystawa 10-18) daje kilka slotów co 30 min.
 *  3. Przeszukiwanie wiązkowe (beam search) po slotach posortowanych wg (start, koniec, id): stan = częściowy plan.
 *     Slot można dołożyć, gdy zdążymy z poprzedniego miejsca: koniec + dojazd + bufor <= start. Do tego:
 *     najwyżej maxEvents wydarzeń, jedno wystąpienie serii (seriesId), suma cen w budżecie,
 *     najwyżej ok. 3-4 h bez przerwy >= 45 min i przerwa >= 45 min, gdy plan przechodzi przez porę obiadu (13:00-14:30).
 *  4. Wygrywa plan z największą sumą punktów minus koszt dojazdu; remis - wcześniejszy start, potem mniejsze id.
 *     Gdy osoba podała język (lang) albo grupę (audience) i choć jedno pasujące wydarzenie mieści się w oknie,
 *     wygrywa najlepszy plan, który ma takie wydarzenie (bez tego dwa przeciętne wydarzenia biły jedno trafione).
 *  5. Wydarzenia skierowane wg źródła do innej grupy (Candidate.mismatch) biorą udział tylko wtedy, gdy bez nich
 *     plan byłby pusty - także w zamiennikach.
 */
public final class DayPlanner {

    static final int BEAM_WIDTH = 300;
    static final int FLEXIBLE_STEP_MIN = 30;
    static final double TRAVEL_PENALTY_PER_MIN = 0.08;
    /**
     * Wolniejsze tempo (laska, wózek, małe dzieci): każda minuta drogi kosztuje prawie dwa razy więcej, a każdy odcinek
     * komunikacją (dojście do przystanku, czekanie, wsiadanie) ma stały koszt - plan woli bliższe punkty i mniej przesiadek.
     */
    static final double TRAVEL_PENALTY_PER_MIN_SLOW = 0.15;
    static final double TRANSIT_LEG_SLOW = 1.5;
    /**
     * Stały plus za każde wydarzenie w planie: dalekie, słabo dopasowane wydarzenie i tak jest lepsze niż pusty plan
     * (bez tego np. 9 km dojazdu "zjadało" całą ocenę i wygrywał plan bez niczego).
     */
    static final double EVENT_BONUS = 5;
    /**
     * Premia za wydarzenie, które nie pasuje do niczego, o co osoba prosiła (zainteresowania, grupa, język, dzieci).
     * Nadal dodatnia - wypełniacz jest lepszy niż pusty plan - ale nie przeważa nad wydarzeniem trafionym.
     */
    static final double EVENT_BONUS_UNMATCHED = 2;
    static final int BREAK_MIN = 45;
    /**
     * "Ok. 3 h bez przerwy": blok od początku pierwszego wydarzenia (bez dojazdu z domu) do końca ostatniego,
     * w którym żadna luka nie ma >= 45 min. Tolerancja do 4 h, żeby dwa dłuższe wydarzenia (spacer 1,5 h + spotkanie 2 h)
     * mogły stać obok siebie; trzy-cztery punkty pod rząd już nie.
     */
    static final int MAX_BLOCK_MIN = 240;
    static final LocalTime LUNCH_FROM = LocalTime.of(13, 0);
    static final LocalTime LUNCH_TO = LocalTime.of(14, 30);
    static final LocalTime MEAL_WINDOW_FROM = LocalTime.of(12, 0);
    static final LocalTime MEAL_WINDOW_TO = LocalTime.of(15, 30);
    static final int MAX_ALTERNATIVES = 2;
    static final int SIMILAR_TIME_MIN = 120; // zamiennik zaczyna się najwyżej 2 h przed/po zastępowanym
    static final int MAX_WHY_PARTS = 4;

    /** Slot = konkretny czas pobytu na wydarzeniu. */
    record Slot(Candidate candidate, ZonedDateTime start, ZonedDateTime end) {
    }

    /** Częściowy plan: lista jednokierunkowa od ostatniego slotu (count <= 5, więc przechodzenie po niej jest tanie). */
    private record State(State prev, Slot slot, Travel travelIn, double score, int count, BigDecimal cost,
                         ZonedDateTime busyStart, boolean crossedLunch, boolean lunchOk, int keys, String key) {

        boolean valid() {
            return !crossedLunch || lunchOk;
        }

        double rank() {
            return valid() ? score : score - 2; // plan bez przerwy obiadowej może się jeszcze naprawić, ale gorzej rokuje
        }

        List<State> chain() {
            List<State> result = new ArrayList<>();
            for (State s = this; s.slot != null; s = s.prev) {
                result.addFirst(s);
            }
            return result;
        }
    }

    private static final Comparator<State> BEST_FIRST = Comparator.comparingDouble(State::rank).reversed()
            .thenComparing(State::key);

    /**
     * Wynik jednego przebiegu układania (dla danego trybu "pod dachem").
     *
     * @param candidates wszystkie wydarzenia, które przeszły odrzucenia (do stats)
     * @param pool       te, z których układaliśmy plan i szukamy zamienników (bez "mismatch", chyba że inaczej pusto)
     */
    private record Schedule(List<State> chosen, List<Evaluation> evaluations, List<Candidate> candidates,
                            List<Candidate> pool, Map<String, List<Slot>> slotsByEvent) {
    }

    public DayPlan plan(List<EventDto> events, PlanParams params, WeatherInfo weather) {
        boolean rain = weather != null && weather.rainLikely();
        List<EventDto> sorted = events.stream()
                .sorted(Comparator.comparing((EventDto e) -> e.start().toInstant()).thenComparing(EventDto::id))
                .toList();

        boolean indoorRelaxed = false;
        Schedule main = schedule(sorted, params, params.indoorOnly() ? IndoorMode.STRICT : IndoorMode.ANY, rain);
        if (params.indoorOnly() && main.chosen().isEmpty()) {
            // Pod dachem wymagane, a nic nie jest potwierdzone jako indoor=true: bierzemy to, co nie jest
            // potwierdzone jako plenerowe - z ostrzeżeniem "brak danych, czy pod dachem".
            Schedule relaxed = schedule(sorted, params, IndoorMode.NOT_FALSE, rain);
            if (!relaxed.chosen().isEmpty()) {
                main = relaxed;
                indoorRelaxed = true;
            }
        }

        List<PlanItem> items = items(main.chosen(), params);
        List<Replacement> replacements = replacements(main, params, rain);
        RainVariant rainVariant = rain && !params.indoorOnly() && !allIndoor(main.chosen())
                ? rainVariant(sorted, params, weather) : null;
        PlanStats stats = stats(main, events.size());
        String message = message(main, stats, params, indoorRelaxed);
        List<ScheduledEvent> scheduled = main.chosen().stream().map(DayPlanner::scheduled).toList();
        return new DayPlan(items, new PlanB(replacements, rainVariant), weather, stats, message, scheduled);
    }

    // ================================================================ układanie

    private Schedule schedule(List<EventDto> events, PlanParams params, IndoorMode mode, boolean rain) {
        EventScorer scorer = new EventScorer(params, mode, rain);
        List<Evaluation> evaluations = events.stream().map(scorer::evaluate).toList();
        List<Candidate> candidates = evaluations.stream()
                .filter(Candidate.class::isInstance).map(Candidate.class::cast).toList();
        List<Candidate> matching = candidates.stream().filter(c -> !c.mismatch()).toList();
        Schedule result = search(evaluations, candidates, matching, params);
        if (result.chosen().isEmpty() && matching.size() < candidates.size()) {
            result = search(evaluations, candidates, candidates, params); // nic innego się nie mieści
        }
        return result;
    }

    private Schedule search(List<Evaluation> evaluations, List<Candidate> candidates, List<Candidate> pool,
                            PlanParams params) {
        List<Slot> slots = new ArrayList<>();
        for (Candidate candidate : pool) {
            slots.addAll(slotsOf(candidate));
        }
        slots.sort(Comparator.comparing((Slot s) -> s.start().toInstant())
                .thenComparing(s -> s.end().toInstant())
                .thenComparing(s -> s.candidate().id()));
        Map<String, List<Slot>> slotsByEvent = slots.stream()
                .collect(Collectors.groupingBy(s -> s.candidate().id(), LinkedHashMap::new, Collectors.toList()));

        State empty = new State(null, null, null, 0, 0, BigDecimal.ZERO, null, false, false, 0, "");
        List<State> beam = new ArrayList<>(List.of(empty));
        State best = empty;
        State bestWithKey = null; // najlepszy plan z wydarzeniem w języku z lang / dla grupy z audience
        for (Slot slot : slots) {
            List<State> added = new ArrayList<>();
            for (State state : beam) {
                State next = extend(state, slot, params);
                if (next != null) {
                    added.add(next);
                    if (next.valid() && isBetter(next, best)) {
                        best = next;
                    }
                    if (next.valid() && next.keys() > 0 && (bestWithKey == null || isBetter(next, bestWithKey))) {
                        bestWithKey = next;
                    }
                }
            }
            beam.addAll(added);
            if (beam.size() > BEAM_WIDTH) {
                beam.sort(BEST_FIRST);
                List<State> kept = new ArrayList<>(beam.subList(0, BEAM_WIDTH));
                if (!kept.contains(empty)) {
                    kept.add(empty); // pusty plan zostaje zawsze - z niego startuje plan od późniejszego slotu
                }
                beam = kept;
            }
        }
        State chosen = bestWithKey != null ? bestWithKey : best;
        return new Schedule(chosen.chain(), evaluations, candidates, pool, slotsByEvent);
    }

    private static boolean isBetter(State candidate, State best) {
        int byScore = Double.compare(candidate.score(), best.score());
        return byScore > 0 || (byScore == 0 && candidate.key().compareTo(best.key()) < 0);
    }

    /** Sloty kandydata: jeden dla zwykłego wydarzenia, kilka (co 30 min) dla elastycznego. */
    static List<Slot> slotsOf(Candidate c) {
        if (!c.flexible()) {
            return List.of(new Slot(c, c.availableFrom(), c.availableFrom().plusMinutes(c.durationMin())));
        }
        List<Slot> result = new ArrayList<>();
        ZonedDateTime t = PlanRequestNormalizer.roundUp(c.availableFrom());
        while (!t.plusMinutes(c.durationMin()).isAfter(c.availableTo())) {
            result.add(new Slot(c, t, t.plusMinutes(c.durationMin())));
            t = t.plusMinutes(FLEXIBLE_STEP_MIN);
        }
        if (result.isEmpty()) {
            result.add(new Slot(c, c.availableFrom(), c.availableFrom().plusMinutes(c.durationMin())));
        }
        return result;
    }

    /** Dołożenie slotu na koniec planu albo null, gdy się nie da. */
    private static State extend(State state, Slot slot, PlanParams params) {
        Candidate c = slot.candidate();
        if (state.count() >= params.maxEvents()) {
            return null;
        }
        for (State s = state; s.slot() != null; s = s.prev()) {
            if (s.slot().candidate().sameAs(c)) {
                return null; // to samo wydarzenie (inny slot, inne źródło, inne kino) albo inne wystąpienie serii
            }
        }
        BigDecimal cost = state.cost().add(c.cost() == null ? BigDecimal.ZERO : c.cost());
        if (params.budget() != null && cost.compareTo(params.budget()) > 0) {
            return null;
        }

        Travel travel = travelTo(state.slot(), c, params);
        int travelMin = travel == null ? 0 : travel.minutes();
        ZonedDateTime earliest = state.slot() == null
                ? params.from().plusMinutes(params.start() == null ? 0 : travelMin + params.bufferMinutes())
                : state.slot().end().plusMinutes(travelMin + params.bufferMinutes());
        if (slot.start().isBefore(earliest)) {
            return null;
        }

        ZonedDateTime busyStart;
        boolean crossedLunch = state.crossedLunch();
        boolean lunchOk = state.lunchOk();
        if (state.slot() == null) {
            busyStart = slot.start();
        } else {
            long gap = Duration.between(state.slot().end().plusMinutes(travelMin), slot.start()).toMinutes();
            busyStart = gap >= BREAK_MIN ? slot.start() : state.busyStart();
            if (gap < BREAK_MIN && Duration.between(busyStart, slot.end()).toMinutes() > MAX_BLOCK_MIN) {
                return null; // ponad ok. 3 h bez przerwy
            }
            ZonedDateTime lunchFrom = slot.start().toLocalDate().atTime(LUNCH_FROM).atZone(params.zone());
            ZonedDateTime lunchTo = slot.start().toLocalDate().atTime(LUNCH_TO).atZone(params.zone());
            if (!state.slot().end().isAfter(lunchTo) && !slot.start().isBefore(lunchFrom)) {
                crossedLunch = true; // między tymi punktami wypada pora obiadu
                lunchOk = lunchOk || gap >= BREAK_MIN;
            }
        }

        double score = state.score() + c.score() + (c.matched() ? EVENT_BONUS : EVENT_BONUS_UNMATCHED)
                - travelCost(travel, params);
        String key = state.key() + slot.start().toOffsetDateTime() + "|" + c.id() + ";";
        return new State(state, slot, travel, score, state.count() + 1, cost, busyStart, crossedLunch, lunchOk,
                state.keys() + (c.keyMatch() ? 1 : 0), key);
    }

    /** Koszt dojazdu w punktach (null = brak startu, bez kosztu). */
    static double travelCost(Travel travel, PlanParams params) {
        if (travel == null) {
            return 0;
        }
        if (!params.slowWalking()) {
            return TRAVEL_PENALTY_PER_MIN * travel.minutes();
        }
        return TRAVEL_PENALTY_PER_MIN_SLOW * travel.minutes()
                + (travel.mode() == TravelEstimator.Mode.TRANSIT ? TRANSIT_LEG_SLOW : 0);
    }

    /** Dojazd z poprzedniego wydarzenia albo z punktu startu; null = brak startu (pierwsze wydarzenie). */
    private static Travel travelTo(Slot previous, Candidate to, PlanParams params) {
        if (previous != null) {
            Candidate from = previous.candidate();
            return TravelEstimator.estimate(from.lat(), from.lng(), to.lat(), to.lng(), params.slowWalking());
        }
        if (params.start() == null) {
            return null;
        }
        return TravelEstimator.estimate(params.start().lat(), params.start().lng(), to.lat(), to.lng(), params.slowWalking());
    }

    // ================================================================ elementy planu

    private static List<PlanItem> items(List<State> chosen, PlanParams params) {
        List<PlanItem> items = new ArrayList<>();
        Slot previous = null;
        ZonedDateTime blockStart = null;
        for (State state : chosen) {
            Slot slot = state.slot();
            Travel travel = state.travelIn();
            String toId = slot.candidate().id();
            if (previous == null) {
                if (travel != null && !travel.samePlace()) {
                    ZonedDateTime arrival = slot.start().minusMinutes(params.bufferMinutes());
                    items.add(travelItem(arrival.minusMinutes(travel.minutes()), arrival, null, toId, travel));
                }
                blockStart = slot.start();
            } else {
                ZonedDateTime arrival = previous.end().plusMinutes(travel.minutes());
                if (!travel.samePlace()) {
                    items.add(travelItem(previous.end(), arrival, previous.candidate().id(), toId, travel));
                }
                int gap = (int) Duration.between(arrival, slot.start()).toMinutes();
                if (gap >= BREAK_MIN) {
                    items.add(new BreakItem(arrival.toOffsetDateTime(), slot.start().toOffsetDateTime(), gap,
                            breakReason(arrival, slot.start(), blockStart)));
                    blockStart = slot.start();
                }
            }
            items.add(eventItem(slot));
            previous = slot;
        }
        return List.copyOf(items);
    }

    private static String breakReason(ZonedDateTime from, ZonedDateTime to, ZonedDateTime blockStart) {
        LocalTime start = from.toLocalTime();
        LocalTime end = to.toLocalTime();
        if (start.isBefore(MEAL_WINDOW_TO) && end.isAfter(MEAL_WINDOW_FROM)) {
            return "Przerwa na posiłek – czas wolny w okolicy następnego punktu (lokalu nie wskazujemy).";
        }
        if (blockStart != null && Duration.between(blockStart, from).toMinutes() >= 150) {
            return "Przerwa na odpoczynek i posiłek po dłuższym bloku.";
        }
        return "Czas wolny przed kolejnym punktem.";
    }

    private static TravelItem travelItem(ZonedDateTime start, ZonedDateTime end, String fromId, String toId, Travel travel) {
        return new TravelItem(start.toOffsetDateTime(), end.toOffsetDateTime(), fromId, toId, travel.mode(),
                travel.distanceKm(), travel.minutes(), true, travel.mapsUrl());
    }

    static EventItem eventItem(Slot slot) {
        Candidate c = slot.candidate();
        EventDto e = c.event();
        EventDto.PriceDto p = e.price();
        PriceInfo price = new PriceInfo(PlanTexts.price(p),
                p == null ? null : p.min(), p == null ? null : p.max(), p == null ? null : p.isFree(), p == null ? null : p.raw());
        VenueInfo venue = new VenueInfo(e.venue().name(), e.venue().address(), e.venue().district(),
                e.venue().lat(), e.venue().lng());
        // Wystawa z godzinami otwarcia: eventStart/eventEnd = godziny otwarcia tego dnia (ze źródła), a nie sztuczne
        // 00:00 początku wystawy; pełne openingHours (z text i days) w osobnym polu.
        ZoneId zone = slot.start().getZone();
        OffsetDateTime eventStart = c.opening() != null ? c.opening().open().toOffsetDateTime()
                : e.start().atZoneSameInstant(zone).toOffsetDateTime();
        OffsetDateTime eventEnd = c.opening() != null ? c.opening().close().toOffsetDateTime()
                : e.end() == null ? null : e.end().atZoneSameInstant(zone).toOffsetDateTime();
        return new EventItem(slot.start().toOffsetDateTime(), slot.end().toOffsetDateTime(), e.id(), e.title(),
                e.category(), c.endEstimated(), c.flexible(), eventStart, eventEnd,
                venue, price, e.indoor(), e.registrationRequired(), e.url(), e.bookingUrl(),
                why(c), c.warnings(), c.opening() == null ? null : e.openingHours());
    }

    static String why(Candidate c) {
        return String.join("; ", c.why().stream().limit(MAX_WHY_PARTS).toList());
    }

    // ================================================================ plan B

    /**
     * Dla każdego wydarzenia 1-2 zamienniki w podobnym czasie (start +-2 h), które mieszczą się w tym samym miejscu planu
     * (z dojazdami i buforem); najpierw indoor=true. Przy ryzyku deszczu pomijamy potwierdzone plenerowe.
     */
    private static List<Replacement> replacements(Schedule schedule, PlanParams params, boolean rain) {
        List<State> chosen = schedule.chosen();
        List<Replacement> result = new ArrayList<>();
        List<Candidate> chosenCandidates = chosen.stream().map(s -> s.slot().candidate()).toList();
        BigDecimal total = chosen.isEmpty() ? BigDecimal.ZERO : chosen.getLast().cost();

        for (int k = 0; k < chosen.size(); k++) {
            Slot current = chosen.get(k).slot();
            Slot before = k > 0 ? chosen.get(k - 1).slot() : null;
            Slot after = k + 1 < chosen.size() ? chosen.get(k + 1).slot() : null;
            BigDecimal othersCost = total.subtract(costOf(current.candidate()));

            List<Slot> options = new ArrayList<>();
            for (Candidate candidate : schedule.pool()) {
                // Nie zamiennik: wydarzenie z planu, inne wystąpienie jego serii, to samo wydarzenie z innego źródła.
                if (chosenCandidates.stream().anyMatch(candidate::sameAs)
                        || (rain && Boolean.FALSE.equals(candidate.event().indoor()))) {
                    continue;
                }
                if (params.budget() != null && othersCost.add(costOf(candidate)).compareTo(params.budget()) > 0) {
                    continue;
                }
                schedule.slotsByEvent().getOrDefault(candidate.id(), List.of()).stream()
                        .filter(slot -> Math.abs(Duration.between(current.start(), slot.start()).toMinutes()) <= SIMILAR_TIME_MIN)
                        .filter(slot -> fits(before, slot, after, params))
                        .findFirst()
                        .ifPresent(options::add);
            }
            options.sort(Comparator.comparing((Slot s) -> !Boolean.TRUE.equals(s.candidate().event().indoor()))
                    .thenComparing(Comparator.comparingDouble((Slot s) -> s.candidate().score()).reversed())
                    .thenComparing(s -> s.start().toInstant())
                    .thenComparing(s -> s.candidate().id()));
            List<Slot> distinct = new ArrayList<>();
            for (Slot option : options) { // dwa zamienniki to dwa różne wydarzenia, nie ta sama seria / ten sam tytuł
                if (distinct.size() < MAX_ALTERNATIVES
                        && distinct.stream().noneMatch(d -> d.candidate().sameAs(option.candidate()))) {
                    distinct.add(option);
                }
            }
            List<Alternative> alternatives = distinct.stream().map(DayPlanner::alternative).toList();
            if (!alternatives.isEmpty()) {
                result.add(new Replacement(current.candidate().id(), alternatives));
            }
        }
        return List.copyOf(result);
    }

    /** Czy slot zmieści się między "before" (albo startem) a "after" - z dojazdami i buforem. */
    private static boolean fits(Slot before, Slot slot, Slot after, PlanParams params) {
        Travel in = travelTo(before, slot.candidate(), params);
        int inMin = in == null ? 0 : in.minutes();
        ZonedDateTime earliest = before == null
                ? params.from().plusMinutes(params.start() == null ? 0 : inMin + params.bufferMinutes())
                : before.end().plusMinutes(inMin + params.bufferMinutes());
        if (slot.start().isBefore(earliest)) {
            return false;
        }
        if (after == null) {
            return true;
        }
        Travel out = TravelEstimator.estimate(slot.candidate().lat(), slot.candidate().lng(),
                after.candidate().lat(), after.candidate().lng(), params.slowWalking());
        return !slot.end().plusMinutes(out.minutes() + params.bufferMinutes()).isAfter(after.start());
    }

    private static Alternative alternative(Slot slot) {
        Candidate c = slot.candidate();
        EventDto e = c.event();
        return new Alternative(e.id(), e.title(), slot.start().toOffsetDateTime(), slot.end().toOffsetDateTime(),
                c.endEstimated(), e.venue().name(), PlanTexts.price(e.price()), e.indoor(), e.url(), why(c));
    }

    private RainVariant rainVariant(List<EventDto> events, PlanParams params, WeatherInfo weather) {
        String risk = weather.rainRisk() == pl.smartapp.backend.weather.RainRisk.HIGH ? "duże" : "średnie";
        PlanParams indoor = params.withIndoorOnly(true);
        Schedule strict = schedule(events, indoor, IndoorMode.STRICT, true);
        if (!strict.chosen().isEmpty()) {
            return new RainVariant("Prognoza: " + risk + " ryzyko deszczu – wariant tylko z wydarzeniami pod dachem (wg źródła).",
                    true, items(strict.chosen(), params));
        }
        Schedule relaxed = schedule(events, indoor, IndoorMode.NOT_FALSE, true);
        if (relaxed.chosen().isEmpty()) {
            return new RainVariant("Prognoza: " + risk + " ryzyko deszczu, ale w tym oknie nie ma wydarzeń, które "
                    + "nie są oznaczone w źródle jako plenerowe.", false, List.of());
        }
        return new RainVariant("Prognoza: " + risk + " ryzyko deszczu. Żadne wydarzenie w tym oknie nie jest w źródle "
                + "potwierdzone jako pod dachem – wariant bez wydarzeń oznaczonych jako plenerowe; "
                + "przy każdym: brak danych, czy pod dachem.", false, items(relaxed.chosen(), params));
    }

    private static boolean allIndoor(List<State> chosen) {
        return !chosen.isEmpty() && chosen.stream().allMatch(s -> Boolean.TRUE.equals(s.slot().candidate().event().indoor()));
    }

    // ================================================================ statystyki i komunikat

    private static PlanStats stats(Schedule schedule, int total) {
        Map<String, Long> counts = schedule.evaluations().stream()
                .filter(Rejected.class::isInstance).map(Rejected.class::cast)
                .collect(Collectors.groupingBy(Rejected::reason, Collectors.counting()));
        Map<String, Integer> rejected = new LinkedHashMap<>();
        for (String reason : EventScorer.REASONS) {
            long count = counts.getOrDefault(reason, 0L);
            if (count > 0) {
                rejected.put(reason, (int) count);
            }
        }
        return new PlanStats(total, schedule.candidates().size(), schedule.chosen().size(), rejected, false);
    }

    private static final Map<String, Function<Integer, String>> HINTS = Map.of(
            "noCoordinates", n -> n + " " + events(n) + " nie ma w źródle lokalizacji, więc nie da się policzyć dojazdu.",
            "unknownTime", n -> n + " " + events(n) + " ma w źródle tylko datę, bez godziny.",
            "outsideWindow", n -> n + " " + events(n) + " zaczyna się przed oknem albo kończy po nim – wydłuż okno (from/to).",
            "tooFar", n -> n + " " + events(n) + " jest dalej niż maxDistanceKm – zwiększ odległość.",
            "overBudget", n -> n + " " + events(n) + " przekracza budżet – zwiększ budget.",
            "unknownPrice", n -> n + " " + events(n) + " nie ma ceny w źródle, a podano budżet – bez budget pojawią się z ceną „brak danych”.",
            "needsNotMet", n -> n + " " + events(n) + " według źródła nie spełnia potrzeb (needs).",
            "notIndoor", n -> n + " " + events(n) + " nie jest w źródle potwierdzonych jako pod dachem – spróbuj bez „pod dachem”.",
            "excluded", n -> n + " " + events(n) + " jest na liście excludeEventIds.",
            "online", n -> n + " " + events(n) + " odbywa się online.");

    private static String message(Schedule schedule, PlanStats stats, PlanParams params, boolean indoorRelaxed) {
        List<State> chosen = schedule.chosen();
        if (!chosen.isEmpty()) {
            int n = chosen.size();
            String text = "Plan: " + n + " " + events(n) + " od " + PlanTexts.hour(chosen.getFirst().slot().start())
                    + " do " + PlanTexts.hour(chosen.getLast().slot().end()) + ".";
            if (indoorRelaxed) {
                text += " Żadne wydarzenie w tym oknie nie jest w źródle potwierdzone jako pod dachem – w planie są takie, "
                        + "które nie są oznaczone jako plenerowe (brak danych, czy pod dachem).";
            }
            return text;
        }
        if (stats.candidates() == 0) {
            return "Nie udało się ułożyć planu: w bazie nie ma wydarzeń w tym oknie. Spróbuj innego dnia albo szerszych godzin.";
        }
        List<String> hints = stats.rejected().entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(3)
                .map(entry -> HINTS.get(entry.getKey()).apply(entry.getValue()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (stats.eligible() > 0) {
            hints.addFirst(stats.eligible() + " " + events(stats.eligible())
                    + " pasuje, ale nie mieści się w oknie razem z dojazdem i buforem – wydłuż okno albo zacznij wcześniej.");
        }
        return "Nie udało się ułożyć planu. " + String.join(" ", hints);
    }

    /** 1 wydarzenie, 2-4 wydarzenia, 5+ wydarzeń (12-14 wydarzeń). */
    static String events(int n) {
        if (n == 1) {
            return "wydarzenie";
        }
        int lastTwo = n % 100;
        int last = n % 10;
        return last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14) ? "wydarzenia" : "wydarzeń";
    }

    private static ScheduledEvent scheduled(State state) {
        Slot slot = state.slot();
        Candidate c = slot.candidate();
        return new ScheduledEvent(c.id(), c.event().title(), slot.start(), slot.end(), c.distanceKm(), c.cost(),
                c.event().indoor());
    }

    private static BigDecimal costOf(Candidate c) {
        return c.cost() == null ? BigDecimal.ZERO : c.cost();
    }
}
