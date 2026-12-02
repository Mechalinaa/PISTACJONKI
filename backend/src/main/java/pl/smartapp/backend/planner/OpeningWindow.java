package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.OpeningHoursDto;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Godziny otwarcia wystawy (EventDto.openingHours, EVENT_SCHEMA v4) w konkretnym dniu planu.
 *
 * Wystawa ma timeKnown=false (start/end = cały okres), więc nie ma godziny startu - ale gdy źródło podaje godziny
 * otwarcia, można ją odwiedzić w dowolnej chwili między "from" a "to". Planner traktuje ją wtedy jak elastyczny slot.
 * Dzień planu musi:
 *  - mieścić się w okresie wystawy (dzień startu .. dzień końca; bez końca - tylko dzień startu),
 *  - być na liście days, gdy źródło ją podaje (days = null: nie wiadomo, w które dni - dopuszczamy z ostrzeżeniem).
 *
 * @param open/close godziny otwarcia tego dnia (ze źródła)
 * @param daysKnown  false = źródło nie mówi, w które dni jest otwarte (days = null)
 */
record OpeningWindow(ZonedDateTime open, ZonedDateTime close, boolean daysKnown) {

    private static final Map<String, DayOfWeek> DAYS = Map.of("mon", DayOfWeek.MONDAY, "tue", DayOfWeek.TUESDAY,
            "wed", DayOfWeek.WEDNESDAY, "thu", DayOfWeek.THURSDAY, "fri", DayOfWeek.FRIDAY, "sat", DayOfWeek.SATURDAY,
            "sun", DayOfWeek.SUNDAY);

    String hoursText() {
        return PlanTexts.hour(open) + "–" + (close.toLocalDate().isAfter(open.toLocalDate()) ? "24:00" : PlanTexts.hour(close));
    }

    /** Godziny otwarcia, z których da się skorzystać (poprawne HH:mm, from < to), albo null. */
    static OpeningHoursDto hours(EventDto event) {
        OpeningHoursDto hours = event.openingHours();
        if (hours == null || time(hours.from()) == null || time(hours.to()) == null) {
            return null;
        }
        return hours.from().compareTo(hours.to()) < 0 ? hours : null;
    }

    /**
     * Pierwszy dzień okna planu, w którym wystawa jest otwarta co najmniej MIN_FLEXIBLE_VISIT_MIN minut w oknie,
     * albo null (nieczynne w dniu planu, poza okresem wystawy albo poza godzinami okna).
     */
    static OpeningWindow find(EventDto event, PlanParams params) {
        OpeningHoursDto hours = hours(event);
        if (hours == null) {
            return null;
        }
        LocalDate first = event.start().atZoneSameInstant(params.zone()).toLocalDate();
        LocalDate last = event.end() == null ? first : event.end().atZoneSameInstant(params.zone()).toLocalDate();
        LocalDate lastPlanDay = params.to().minusNanos(1).toLocalDate();
        for (LocalDate day = params.from().toLocalDate(); !day.isAfter(lastPlanDay); day = day.plusDays(1)) {
            if (day.isBefore(first) || day.isAfter(last) || !openOn(hours, day)) {
                continue;
            }
            ZonedDateTime open = at(day, hours.from(), params);
            ZonedDateTime close = at(day, hours.to(), params);
            ZonedDateTime from = open.isAfter(params.from()) ? open : params.from();
            ZonedDateTime to = close.isBefore(params.to()) ? close : params.to();
            if (Duration.between(from, to).toMinutes() >= EventScorer.MIN_FLEXIBLE_VISIT_MIN) {
                return new OpeningWindow(open, close, hours.days() != null);
            }
        }
        return null;
    }

    static boolean openOn(OpeningHoursDto hours, LocalDate day) {
        return hours.days() == null || hours.days().stream().map(DAYS::get).anyMatch(day.getDayOfWeek()::equals);
    }

    /** "24:00" = koniec dnia (północ następnego dnia). */
    private static ZonedDateTime at(LocalDate day, String time, PlanParams params) {
        if ("24:00".equals(time)) {
            return day.plusDays(1).atStartOfDay(params.zone());
        }
        return day.atTime(time(time)).atZone(params.zone());
    }

    private static LocalTime time(String value) {
        if ("24:00".equals(value)) {
            return LocalTime.MAX;
        }
        try {
            return value == null ? null : LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
