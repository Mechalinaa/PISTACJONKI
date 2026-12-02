package pl.smartapp.backend.dayplans;

import pl.smartapp.backend.events.dto.EventDto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Walidacja harmonogramu przed zapisem (wynik generowania i każda edycja). Czysta logika, bez Springa.
 *
 *  - każdy punkt: początek przed końcem, w oknie planu;
 *  - punkty w kolejności listy nie nakładają się (koniec poprzedniego <= początek następnego);
 *  - EVENT wskazuje istniejące wydarzenie, które trwa w dniu planu, ma znaną godzinę, a punkt mieści się
 *    w jego rzeczywistych godzinach (przy nieznanym końcu punkt musi zaczynać się o godzinie ze źródła);
 *  - suma znanych kosztów nie przekracza budżetu (gdy jest).
 */
public final class DayPlanValidator {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private DayPlanValidator() {
    }

    /**
     * @param events wyszukiwanie wydarzenia po id; pusty wynik = nie istnieje
     * @return lista problemów po polsku (pusta = plan poprawny)
     */
    public static List<String> validate(List<ScheduleItem> items, LocalDate date, LocalTime windowStart, LocalTime windowEnd,
                                        BigDecimal budget, Function<String, Optional<EventDto>> events, ZoneId zone) {
        List<String> problems = new ArrayList<>();
        ScheduleItem previous = null;
        for (ScheduleItem item : items) {
            String name = "„" + item.title() + "” (" + range(item) + ")";
            if (!item.startTime().isBefore(item.endTime())) {
                problems.add(name + ": początek musi być przed końcem.");
            }
            if (item.startTime().isBefore(windowStart) || item.endTime().isAfter(windowEnd)) {
                problems.add(name + ": poza godzinami planu " + HOUR.format(windowStart) + "–" + HOUR.format(windowEnd) + ".");
            }
            if (previous != null && item.startTime().isBefore(previous.endTime())) {
                problems.add(name + " nakłada się na „" + previous.title() + "” (" + range(previous) + ").");
            }
            if (item.type() == DayPlanItem.Type.EVENT) {
                checkEvent(item, name, date, events, zone).ifPresent(problems::add);
            } else if (item.eventId() != null) {
                problems.add(name + ": powiązanie z wydarzeniem ma tylko punkt typu EVENT.");
            }
            previous = item;
        }
        BigDecimal total = totalKnownCost(items);
        if (budget != null && total != null && total.compareTo(budget) > 0) {
            problems.add("Plan kosztuje co najmniej " + total.stripTrailingZeros().toPlainString() + " zł, a budżet to "
                    + budget.stripTrailingZeros().toPlainString() + " zł.");
        }
        return problems;
    }

    static BigDecimal totalKnownCost(List<ScheduleItem> items) {
        return items.stream().map(ScheduleItem::estimatedCost).filter(java.util.Objects::nonNull)
                .reduce(null, (a, b) -> a == null ? b : a.add(b));
    }

    private static Optional<String> checkEvent(ScheduleItem item, String name, LocalDate date,
                                               Function<String, Optional<EventDto>> events, ZoneId zone) {
        if (item.eventId() == null) {
            return Optional.of(name + ": punkt typu EVENT musi wskazywać wydarzenie z bazy (eventId).");
        }
        Optional<EventDto> found = events.apply(item.eventId());
        if (found.isEmpty()) {
            return Optional.of(name + ": wydarzenie " + item.eventId() + " nie istnieje.");
        }
        EventDto event = found.get();
        if (Boolean.FALSE.equals(event.timeKnown())) {
            return Optional.of(name + ": organizator nie podał godziny – tego wydarzenia nie da się wpisać w plan.");
        }
        ZonedDateTime start = event.start().atZoneSameInstant(zone);
        ZonedDateTime end = event.end() == null ? null : event.end().atZoneSameInstant(zone);
        LocalDate lastDay = end == null ? start.toLocalDate() : end.minusNanos(1).toLocalDate();
        if (date.isBefore(start.toLocalDate()) || date.isAfter(lastDay)) {
            return Optional.of(name + ": wydarzenie nie odbywa się tego dnia.");
        }
        LocalTime from = start.toLocalDate().isBefore(date) ? LocalTime.MIDNIGHT : start.toLocalTime();
        if (end == null) {
            // Nieznany koniec: wiemy tylko, kiedy się zaczyna.
            return item.startTime().equals(from) ? Optional.empty()
                    : Optional.of(name + ": wydarzenie zaczyna się o " + HOUR.format(from) + ".");
        }
        LocalTime to = end.toLocalDate().isAfter(date) ? LocalTime.of(23, 59) : end.toLocalTime();
        if (item.startTime().isBefore(from) || item.endTime().isAfter(to)) {
            return Optional.of(name + ": wydarzenie trwa " + HOUR.format(from) + "–" + HOUR.format(to) + ".");
        }
        return Optional.empty();
    }

    private static String range(ScheduleItem item) {
        return HOUR.format(item.startTime()) + "–" + HOUR.format(item.endTime());
    }
}
