package pl.smartapp.backend.dayplans;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.PlanItem;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.PriceInfo;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanItem.VenueInfo;
import pl.smartapp.backend.planner.TravelEstimator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** DayScheduleBuilder (posiłki w lukach, nic się nie nakłada) i DayPlanValidator (konflikty, godziny, budżet). */
class DaySchedulePlanningTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDate DATE = LocalDate.of(2026, 12, 5);

    private static OffsetDateTime at(int hour, int minute) {
        return DATE.atTime(hour, minute).atZone(ZONE).toOffsetDateTime();
    }

    private static EventItem event(String id, int fromH, int fromM, int toH, int toM, BigDecimal min, Boolean free) {
        return new EventItem(at(fromH, fromM), at(toH, toM), id, "Wydarzenie " + id, "muzyka", false, false,
                at(fromH, fromM), at(toH, toM), new VenueInfo("Miejsce " + id, "ul. Testowa 1", "Wrzeszcz", 54.4, 18.6),
                new PriceInfo("x", min, min, free, null), null, null, "https://example.com/" + id, null, "pasuje", List.of());
    }

    private static TravelItem travel(int fromH, int fromM, int toH, int toM, String toId) {
        return new TravelItem(at(fromH, fromM), at(toH, toM), null, toId, TravelEstimator.Mode.WALK, 1.0, 20, true, null);
    }

    private static List<ScheduleItem> build(List<PlanItem> items, int fromHour, int toHour) {
        ZonedDateTime from = DATE.atTime(fromHour, 0).atZone(ZONE);
        ZonedDateTime to = DATE.atTime(toHour, 0).atZone(ZONE);
        return DayScheduleBuilder.build(items, from, to, ZONE);
    }

    @Test
    void addsMealsIntoFreeGapsWithoutOverlapping() {
        List<ScheduleItem> schedule = build(List.of(
                travel(10, 40, 11, 0, "a"),
                event("a", 11, 0, 12, 0, new BigDecimal("15"), false),
                event("b", 13, 0, 15, 0, BigDecimal.ZERO, true),
                event("c", 19, 0, 21, 0, null, null)), 9, 21);

        assertThat(schedule).extracting(ScheduleItem::title)
                .contains("Śniadanie", "Obiad", "Kolacja", "Wydarzenie a", "Wydarzenie b", "Wydarzenie c");
        assertNoOverlap(schedule);
        ScheduleItem breakfast = byTitle(schedule, "Śniadanie");
        assertThat(breakfast.startTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(breakfast.endTime()).isEqualTo(LocalTime.of(10, 0));
        assertThat(breakfast.estimatedCost()).as("nie wymyślamy ceny posiłku").isNull();
        // obiad w luce 12:00-13:00, a nie na dojeździe ani na wydarzeniu
        assertThat(byTitle(schedule, "Obiad").startTime()).isEqualTo(LocalTime.of(12, 0));
        // dojazd dopisany do punktu, do którego prowadzi
        assertThat(byTitle(schedule, "Wydarzenie a").travelTimeMinutes()).isEqualTo(20);
        // nieznana cena zostaje nieznana, bezpłatne = 0
        assertThat(byTitle(schedule, "Wydarzenie c").estimatedCost()).isNull();
        assertThat(byTitle(schedule, "Wydarzenie b").estimatedCost()).isEqualByComparingTo("0");
    }

    @Test
    void plannerMealBreakIsNotDuplicatedAndWindowIsRespected() {
        List<ScheduleItem> schedule = build(List.of(
                event("a", 11, 0, 12, 30, BigDecimal.ZERO, true),
                new BreakItem(at(12, 30), at(14, 0), 90, "Przerwa na posiłek – czas wolny w okolicy następnego punktu (lokalu nie wskazujemy)."),
                event("b", 14, 0, 16, 0, BigDecimal.ZERO, true)), 11, 17);

        assertThat(schedule).filteredOn(i -> i.type() == DayPlanItem.Type.MEAL).hasSize(1);
        assertThat(schedule).extracting(ScheduleItem::title).doesNotContain("Śniadanie", "Kolacja", "Obiad");
        assertThat(schedule).allMatch(i -> !i.startTime().isBefore(LocalTime.of(11, 0)) && !i.endTime().isAfter(LocalTime.of(17, 0)));
    }

    @Test
    void validatorDetectsOverlapsWrongHoursAndBudget() {
        EventDto concert = new EventDto("c1", "Koncert", null, "muzyka", List.of(), at(18, 0), at(20, 0),
                new EventDto.VenueDto("Sala", null, null, null, null), new EventDto.PriceDto(new BigDecimal("40"), null, "PLN", false, null),
                null, null, List.of(), null, null, new EventDto.SourceDto("x", "https://example.com"), "https://example.com",
                at(8, 0), true, null, null, null, null, null, null, null);
        Map<String, EventDto> db = Map.of("c1", concert);

        List<ScheduleItem> items = new ArrayList<>(List.of(
                item(DayPlanItem.Type.MEAL, null, "Obiad", 12, 0, 13, 0, null),
                item(DayPlanItem.Type.OTHER, null, "Kawa", 12, 30, 13, 30, new BigDecimal("12")),
                item(DayPlanItem.Type.EVENT, "c1", "Koncert", 17, 0, 18, 0, new BigDecimal("40"))));

        List<String> problems = DayPlanValidator.validate(items, DATE, LocalTime.of(9, 0), LocalTime.of(21, 0),
                new BigDecimal("30"), id -> Optional.ofNullable(db.get(id)), ZONE);

        assertThat(problems).anyMatch(p -> p.contains("„Kawa”") && p.contains("nakłada się na „Obiad”"));
        assertThat(problems).anyMatch(p -> p.contains("wydarzenie trwa 18:00–20:00"));
        assertThat(problems).anyMatch(p -> p.contains("budżet to 30 zł"));

        // poprawiony plan przechodzi
        List<ScheduleItem> fixed = List.of(
                item(DayPlanItem.Type.MEAL, null, "Obiad", 12, 0, 13, 0, null),
                item(DayPlanItem.Type.EVENT, "c1", "Koncert", 18, 0, 20, 0, new BigDecimal("40")));
        assertThat(DayPlanValidator.validate(fixed, DATE, LocalTime.of(9, 0), LocalTime.of(21, 0), null,
                id -> Optional.ofNullable(db.get(id)), ZONE)).isEmpty();
        // wydarzenie z innego dnia
        assertThat(DayPlanValidator.validate(fixed, DATE.plusDays(1), LocalTime.of(9, 0), LocalTime.of(21, 0), null,
                id -> Optional.ofNullable(db.get(id)), ZONE)).anyMatch(p -> p.contains("nie odbywa się tego dnia"));
    }

    private static ScheduleItem item(DayPlanItem.Type type, String eventId, String title, int fh, int fm, int th, int tm,
                                     BigDecimal cost) {
        return new ScheduleItem(type, eventId, title, null, LocalTime.of(fh, fm), LocalTime.of(th, tm), null, null, cost, null, null);
    }

    private static ScheduleItem byTitle(List<ScheduleItem> items, String title) {
        return items.stream().filter(i -> i.title().equals(title)).findFirst().orElseThrow();
    }

    private static void assertNoOverlap(List<ScheduleItem> items) {
        for (int i = 1; i < items.size(); i++) {
            assertThat(items.get(i).startTime()).isAfterOrEqualTo(items.get(i - 1).endTime());
        }
    }
}
