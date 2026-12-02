package pl.smartapp.backend.dayplans;

import pl.smartapp.backend.planner.PlanItem;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Harmonogram całego dnia z wyniku plannera (POST /api/plans). Czysta logika, bez Springa.
 *
 * Wydarzenia, dojazdy i przerwy układa istniejący planner (DayPlanner: brak nakładania, rzeczywiste godziny,
 * budżet, odległości). Tu tylko:
 *  - zamieniamy elementy plannera na punkty planu (EVENT / MEAL / BREAK / FREE_TIME), dojazd dopisujemy do punktu,
 *    do którego prowadzi;
 *  - dokładamy posiłki (śniadanie, obiad, kolacja) w WOLNYCH lukach – bez lokalu i bez ceny (nie wymyślamy ich),
 *    tylko gdy planner nie zaplanował już przerwy na posiłek w tej porze;
 *  - reszta wolnego czasu zostaje pusta: nie wypełniamy każdej minuty.
 */
public final class DayScheduleBuilder {

    static final int MEAL_MINUTES = 60;
    static final int MIN_MEAL_MINUTES = 30;
    static final String MEAL_NOTE = "Lokal wybierasz sam – nie polecamy konkretnych miejsc. Koszt nieznany.";

    private record Window(String title, LocalTime from, LocalTime to) {
    }

    private static final List<Window> MEALS = List.of(
            new Window("Śniadanie", LocalTime.of(7, 0), LocalTime.of(10, 30)),
            new Window("Obiad", LocalTime.of(12, 0), LocalTime.of(15, 30)),
            new Window("Kolacja", LocalTime.of(17, 30), LocalTime.of(21, 0)));

    private record Interval(LocalTime start, LocalTime end) {
        long minutes() {
            return ChronoUnit.MINUTES.between(start, end);
        }
    }

    private DayScheduleBuilder() {
    }

    /**
     * @param items punkty plannera w kolejności czasu
     * @param from  początek okna planu
     * @param to    koniec okna planu (północ = 23:59 tego dnia)
     */
    public static List<ScheduleItem> build(List<PlanItem> items, ZonedDateTime from, ZonedDateTime to, ZoneId zone) {
        LocalDate date = from.toLocalDate();
        LocalTime windowStart = from.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        LocalTime windowEnd = local(to, date, zone);

        List<ScheduleItem> result = new ArrayList<>();
        List<Interval> busy = new ArrayList<>();
        TravelItem pendingTravel = null;
        for (PlanItem item : items) {
            switch (item) {
                case TravelItem travel -> {
                    pendingTravel = travel;
                    busy.add(new Interval(local(travel.start(), date, zone), local(travel.end(), date, zone)));
                }
                case BreakItem pause -> {
                    ScheduleItem converted = fromBreak(pause, date, zone);
                    result.add(converted);
                    busy.add(new Interval(converted.startTime(), converted.endTime()));
                }
                case EventItem event -> {
                    ScheduleItem converted = fromEvent(event, pendingTravel, date, zone);
                    result.add(converted);
                    busy.add(new Interval(converted.startTime(), converted.endTime()));
                    pendingTravel = null;
                }
            }
        }

        for (Window meal : MEALS) {
            if (hasMealIn(result, meal)) {
                continue;
            }
            LocalTime slotFrom = max(meal.from(), windowStart);
            LocalTime slotTo = min(meal.to(), windowEnd);
            if (ChronoUnit.MINUTES.between(slotFrom, slotTo) < MIN_MEAL_MINUTES) {
                continue;
            }
            for (Interval gap : gaps(busy, slotFrom, slotTo)) {
                LocalTime start = roundUpToQuarter(gap.start());
                long length = Math.min(MEAL_MINUTES, ChronoUnit.MINUTES.between(start, gap.end()));
                if (length >= MIN_MEAL_MINUTES) {
                    LocalTime end = start.plusMinutes(length);
                    result.add(new ScheduleItem(DayPlanItem.Type.MEAL, null, meal.title(), MEAL_NOTE, start, end,
                            nearbyLocation(result, start), null, null, null, null));
                    busy.add(new Interval(start, end));
                    break;
                }
            }
        }

        result.sort(Comparator.comparing(ScheduleItem::startTime));
        return List.copyOf(result);
    }

    private static ScheduleItem fromEvent(EventItem e, TravelItem travel, LocalDate date, ZoneId zone) {
        String description = e.why();
        if (e.endEstimated()) {
            description = (description == null ? "" : description + ". ") + "Organizator nie podał końca – koniec szacunkowy.";
        }
        String location = e.venue().name() + (e.venue().district() == null ? "" : ", " + e.venue().district());
        return new ScheduleItem(DayPlanItem.Type.EVENT, e.eventId(), e.title(), description,
                local(e.start(), date, zone), local(e.end(), date, zone), location, e.venue().address(),
                cost(e.price()), travel == null ? null : travel.minutes(), e.url());
    }

    /** Koszt wydarzenia: 0 = potwierdzone bezpłatne, cena minimalna ze źródła, null = nieznany (nie zgadujemy). */
    static BigDecimal cost(PlanItem.PriceInfo price) {
        if (price == null) {
            return null;
        }
        if (Boolean.TRUE.equals(price.isFree())) {
            return BigDecimal.ZERO;
        }
        return price.min() != null ? price.min() : price.max();
    }

    private static ScheduleItem fromBreak(BreakItem pause, LocalDate date, ZoneId zone) {
        String reason = pause.reason() == null ? "" : pause.reason();
        DayPlanItem.Type type;
        String title;
        if (reason.contains("posiłek")) {
            type = DayPlanItem.Type.MEAL;
            title = "Przerwa na posiłek";
        } else if (reason.contains("odpoczynek")) {
            type = DayPlanItem.Type.BREAK;
            title = "Odpoczynek";
        } else {
            type = DayPlanItem.Type.FREE_TIME;
            title = "Czas wolny";
        }
        return new ScheduleItem(type, null, title, reason, local(pause.start(), date, zone), local(pause.end(), date, zone),
                null, null, null, null, null);
    }

    private static boolean hasMealIn(List<ScheduleItem> items, Window window) {
        return items.stream().anyMatch(i -> i.type() == DayPlanItem.Type.MEAL
                && i.startTime().isBefore(window.to()) && i.endTime().isAfter(window.from()));
    }

    /** Wolne odcinki w [from, to] po odjęciu zajętych (wydarzenia, dojazdy, przerwy). */
    private static List<Interval> gaps(List<Interval> busy, LocalTime from, LocalTime to) {
        List<Interval> sorted = busy.stream().sorted(Comparator.comparing(Interval::start)).toList();
        List<Interval> gaps = new ArrayList<>();
        LocalTime cursor = from;
        for (Interval interval : sorted) {
            if (!interval.end().isAfter(cursor)) {
                continue;
            }
            if (!interval.start().isBefore(to)) {
                break;
            }
            if (interval.start().isAfter(cursor)) {
                gaps.add(new Interval(cursor, interval.start()));
            }
            cursor = max(cursor, interval.end());
        }
        if (cursor.isBefore(to)) {
            gaps.add(new Interval(cursor, to));
        }
        return gaps.stream().filter(g -> g.minutes() > 0).toList();
    }

    /** Posiłek „w okolicy” następnego (albo poprzedniego) wydarzenia – tylko nazwa miejsca z planu, bez lokalu. */
    private static String nearbyLocation(List<ScheduleItem> items, LocalTime at) {
        ScheduleItem next = items.stream().filter(i -> i.type() == DayPlanItem.Type.EVENT && !i.startTime().isBefore(at))
                .min(Comparator.comparing(ScheduleItem::startTime)).orElse(null);
        ScheduleItem previous = items.stream().filter(i -> i.type() == DayPlanItem.Type.EVENT && !i.endTime().isAfter(at))
                .max(Comparator.comparing(ScheduleItem::endTime)).orElse(null);
        ScheduleItem near = next != null ? next : previous;
        return near == null || near.location() == null ? null : "W okolicy: " + near.location();
    }

    /** Czas lokalny w dniu planu; wszystko po północy (koniec okna, koniec wydarzenia) przycinamy do 23:59. */
    static LocalTime local(OffsetDateTime time, LocalDate date, ZoneId zone) {
        return local(time.atZoneSameInstant(zone), date, zone);
    }

    static LocalTime local(ZonedDateTime time, LocalDate date, ZoneId zone) {
        ZonedDateTime local = time.withZoneSameInstant(zone);
        if (local.toLocalDate().isAfter(date)) {
            return LocalTime.of(23, 59);
        }
        if (local.toLocalDate().isBefore(date)) {
            return LocalTime.MIDNIGHT;
        }
        return local.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
    }

    private static LocalTime roundUpToQuarter(LocalTime time) {
        int minutes = time.getHour() * 60 + time.getMinute();
        int rounded = (minutes + 14) / 15 * 15;
        return rounded >= 24 * 60 ? LocalTime.of(23, 59) : LocalTime.of(rounded / 60, rounded % 60);
    }

    private static LocalTime max(LocalTime a, LocalTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalTime min(LocalTime a, LocalTime b) {
        return a.isBefore(b) ? a : b;
    }
}
