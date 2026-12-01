package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.smartapp.backend.planner.PlannerFixtures.FAR;
import static pl.smartapp.backend.planner.PlannerFixtures.START;
import static pl.smartapp.backend.planner.PlannerFixtures.at;
import static pl.smartapp.backend.planner.PlannerFixtures.build;
import static pl.smartapp.backend.planner.PlannerFixtures.ev;
import static pl.smartapp.backend.planner.PlannerFixtures.params;
import static pl.smartapp.backend.planner.PlannerFixtures.window;

/** Czysta logika plannera - bez Springa, bazy i bieżącej daty (zegar i dane z PlannerFixtures). */
class DayPlannerTest {

    private final DayPlanner planner = new DayPlanner();

    // ---------------------------------------------------------------- harmonogram

    @Test
    void scheduleHasNoOverlapsIncludingTravelAndBuffer() {
        List<EventDto> data = build(
                ev("a", "12:00", "13:00"),
                ev("b-far", "13:05", "14:00").at(FAR),     // nie zdążymy: dojazd komunikacją + bufor
                ev("c", "13:30", "14:30"),                 // to samo miejsce co "a" - 0 min + bufor 10 min
                ev("d", "15:20", "16:30").at(FAR),
                ev("e", "17:00", "18:00"));

        DayPlan plan = planner.plan(data, params(window("11:00", "20:00")), null);

        assertThat(eventIds(plan)).doesNotContain("b-far").isNotEmpty();
        assertNoOverlaps(plan.items());
        assertBuffersRespected(plan.items(), 10);
        assertThat(plan.items()).filteredOn(TravelItem.class::isInstance)
                .allSatisfy(t -> assertThat(((TravelItem) t).estimated()).isTrue());
    }

    @Test
    void travelFromStartComesRightBeforeFirstEventAndIsEstimated() {
        DayPlan plan = planner.plan(build(ev("far", "14:00", "15:00").at(FAR)), params(window("12:00", "20:00")), null);

        TravelItem travel = (TravelItem) plan.items().getFirst();
        assertThat(travel.fromEventId()).isNull();
        assertThat(travel.toEventId()).isEqualTo("far");
        assertThat(travel.mode()).isEqualTo(TravelEstimator.Mode.TRANSIT);
        assertThat(travel.end()).isEqualTo(at("13:50")); // 10 min bufora przed startem
        assertThat(travel.mapsUrl()).contains("travelmode=transit");
    }

    @Test
    void dateOnlyEventsNeverGoToTheSchedule() {
        DayPlan plan = planner.plan(build(
                ev("date-only", "00:00", null).dateOnly(),
                ev("known", "15:00", "16:00")), params(window("10:00", "22:00")), null);

        assertThat(eventIds(plan)).containsExactly("known");
        assertThat(plan.stats().rejected()).containsEntry("unknownTime", 1);
    }

    @Test
    void eventsWithoutCoordinatesAreOnlyInStats() {
        DayPlan plan = planner.plan(build(
                ev("no-geo", "12:00", "13:00").noCoordinates(),
                ev("geo", "15:00", "16:00")), params(window("10:00", "22:00")), null);

        assertThat(eventIds(plan)).containsExactly("geo");
        assertThat(plan.stats().rejected()).containsEntry("noCoordinates", 1);
        assertThat(plan.stats().candidates()).isEqualTo(2);
        assertThat(plan.stats().eligible()).isEqualTo(1);
    }

    @Test
    void eventWithoutEndGetsCategoryDurationMarkedAsEstimate() {
        DayPlan plan = planner.plan(build(ev("concert", "19:00", null).category("muzyka")), params(window("18:00", "23:00")), null);

        EventItem item = events(plan).getFirst();
        assertThat(item.endEstimated()).isTrue();
        assertThat(item.end()).isEqualTo(at("21:00")); // muzyka = 120 min
        assertThat(item.eventEnd()).isNull();           // źródło nie podaje - nie wpisujemy szacunku jako danych
        assertThat(item.warnings()).anySatisfy(w -> assertThat(w).contains("ok. 120 min (szacunek)"));
    }

    @Test
    void endBeforeStartInSourceIsTreatedAsUnknownEnd() {
        DayPlan plan = planner.plan(build(ev("broken", "19:00", "18:00").category("teatr")), params(window("18:00", "23:00")), null);

        EventItem item = events(plan).getFirst();
        assertThat(item.endEstimated()).isTrue();
        assertThat(item.end()).isEqualTo(at("21:00"));
    }

    @Test
    void eventOutsideWindowIsRejected() {
        DayPlan plan = planner.plan(build(
                ev("started", "09:00", "11:00"),
                ev("ends-late", "21:00", "23:00"),
                ev("inside", "12:00", "13:00")), params(window("10:00", "22:00")), null);

        assertThat(eventIds(plan)).containsExactly("inside");
        assertThat(plan.stats().rejected()).containsEntry("outsideWindow", 2);
    }

    @Test
    void longExhibitionIsAFlexibleSlotPutIntoAGap() {
        DayPlan plan = planner.plan(build(
                ev("exhibition", "10:00", "18:00").category("wystawa"),
                ev("morning", "11:00", "12:00").category("warsztaty"),
                ev("evening", "17:30", "19:00").category("teatr")), params(window("10:30", "20:00")), null);

        assertThat(eventIds(plan)).contains("morning", "exhibition", "evening");
        EventItem exhibition = events(plan).stream().filter(e -> e.eventId().equals("exhibition")).findFirst().orElseThrow();
        assertThat(exhibition.flexible()).isTrue();
        assertThat(Duration.between(exhibition.start(), exhibition.end()).toMinutes()).isEqualTo(75);
        assertThat(exhibition.eventStart()).isEqualTo(at("10:00"));
        assertThat(exhibition.eventEnd()).isEqualTo(at("18:00"));
        assertThat(exhibition.warnings()).anySatisfy(w -> assertThat(w).contains("czas wizyty przyjęto ok. 75 min"));
        assertNoOverlaps(plan.items());
    }

    @Test
    void onlyOneOccurrenceOfASeries() {
        DayPlan plan = planner.plan(build(
                ev("s-1", "12:00", "13:00").series("cykl"),
                ev("s-2", "16:00", "17:00").series("cykl")), params(window("10:00", "22:00")), null);

        assertThat(eventIds(plan)).hasSize(1);
        assertThat(plan.planB().replacements()).isEmpty(); // drugie wystąpienie serii nie jest zamiennikiem
    }

    @Test
    void mealBreakWhenThePlanGoesThroughLunchTime() {
        DayPlan plan = planner.plan(build(
                ev("late-morning", "11:00", "12:45"),
                ev("early-afternoon", "13:00", "14:00"),
                ev("afternoon", "15:00", "16:00")), params(window("10:30", "18:00")), null);

        List<BreakItem> breaks = plan.items().stream().filter(BreakItem.class::isInstance).map(BreakItem.class::cast).toList();
        assertThat(breaks).anySatisfy(b -> {
            assertThat(b.minutes()).isGreaterThanOrEqualTo(45);
            assertThat(b.reason()).contains("posiłek").contains("lokalu nie wskazujemy");
        });
    }

    @Test
    void noMoreThanAboutThreeHoursWithoutABreak() {
        // Pięć godzinnych wydarzeń co 70 min w jednym miejscu - wszystkie naraz to >5 h bez przerwy;
        // najwyżej trzy pod rząd (3 h 20 min), potem musi być luka >= 45 min.
        List<EventDto> data = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            OffsetDateTime start = at("16:00").plusMinutes(70L * i);
            data.add(ev("e" + i, start.toString(), start.plusMinutes(60).toString()).build());
        }
        DayPlan plan = planner.plan(data, params(window("15:00", "23:00").withMaxEvents(5)), null);

        List<EventItem> events = events(plan);
        assertThat(events).hasSizeLessThan(5);
        OffsetDateTime blockStart = events.getFirst().start();
        for (int i = 1; i < events.size(); i++) {
            long gap = Duration.between(events.get(i - 1).end(), events.get(i).start()).toMinutes();
            if (gap >= 45) {
                blockStart = events.get(i).start();
            }
            assertThat(Duration.between(blockStart, events.get(i).end()).toMinutes()).isLessThanOrEqualTo(DayPlanner.MAX_BLOCK_MIN);
        }
    }

    @Test
    void maxEventsLimitsThePlan() {
        List<EventDto> data = build(
                ev("a", "11:00", "12:00"), ev("b", "13:00", "14:00"), ev("c", "15:00", "16:00"),
                ev("d", "17:00", "18:00"), ev("e", "19:00", "20:00"), ev("f", "21:00", "21:45"));

        assertThat(eventIds(planner.plan(data, params(window("10:00", "22:00")), null))).hasSize(4);     // domyślnie 4
        assertThat(eventIds(planner.plan(data, params(window("10:00", "22:00").withMaxEvents(2)), null))).hasSize(2);
    }

    @Test
    void sameInputInAnyOrderGivesTheSamePlan() {
        List<EventDto> data = new ArrayList<>(build(
                ev("a", "12:00", "13:00"), ev("b", "12:00", "13:00"), ev("c", "14:00", "15:00").at(FAR),
                ev("d", "14:00", "15:00"), ev("e", "16:00", "17:00"), ev("f", "16:00", "17:00").at(FAR),
                ev("g", "18:00", "19:30").category("muzyka")));
        PlanParams params = params(window("11:00", "21:00").withInterests(List.of("muzyka")));
        List<PlanItem> expected = planner.plan(data, params, null).items();

        Random random = new Random(42);
        for (int i = 0; i < 10; i++) {
            Collections.shuffle(data, random);
            assertThat(planner.plan(data, params, null).items()).isEqualTo(expected);
        }
        // remis: dwa identyczne wydarzenia o tej samej godzinie - wygrywa mniejsze id
        assertThat(eventIds(planner.plan(data, params, null))).contains("a").doesNotContain("b");
    }

    @Test
    void emptyPlanExplainsWhatToLoosen() {
        DayPlan plan = planner.plan(build(
                ev("x", "12:00", "13:00").noCoordinates(),
                ev("y", "14:00", "15:00").noCoordinates(),
                ev("z", "16:00", "17:00").paid(50)), params(window("10:00", "22:00").withBudget(BigDecimal.ZERO)), null);

        assertThat(plan.items()).isEmpty();
        assertThat(plan.message()).startsWith("Nie udało się ułożyć planu.")
                .contains("2 wydarzenia nie ma w źródle lokalizacji")
                .contains("przekracza budżet");
        assertThat(plan.stats().scheduled()).isZero();
    }

    @Test
    void emptyDatabaseWindowHasOwnMessage() {
        DayPlan plan = planner.plan(List.of(), params(window("10:00", "22:00")), null);
        assertThat(plan.message()).contains("w bazie nie ma wydarzeń w tym oknie");
    }

    @Test
    void excludedAndTooFarEventsAreRejected() {
        DayPlan plan = planner.plan(build(
                ev("excluded", "12:00", "13:00"),
                ev("far", "14:00", "15:00").at(FAR),
                ev("ok", "16:00", "17:00")),
                params(window("10:00", "22:00").withExcludeEventIds(List.of("excluded")).withMaxDistanceKm(1.0)), null);

        assertThat(eventIds(plan)).containsExactly("ok");
        assertThat(plan.stats().rejected()).containsEntry("excluded", 1).containsEntry("tooFar", 1);
    }

    // ---------------------------------------------------------------- budżet

    @Test
    void budgetZeroMeansOnlyConfirmedFree() {
        DayPlan plan = planner.plan(build(
                ev("free", "12:00", "13:00"),
                ev("paid", "14:00", "15:00").paid(20),
                ev("unknown", "16:00", "17:00").unknownPrice()),
                params(window("10:00", "22:00").withBudget(BigDecimal.ZERO)), null);

        assertThat(eventIds(plan)).containsExactly("free");
        assertThat(plan.stats().rejected()).containsEntry("overBudget", 1).containsEntry("unknownPrice", 1);
    }

    @Test
    void positiveBudgetCapsTheSumAndExcludesUnknownPrice() {
        DayPlan plan = planner.plan(build(
                ev("a", "12:00", "13:00").paid(20),
                ev("b", "15:00", "16:00").paid(20),
                ev("unknown", "17:00", "18:00").unknownPrice()),
                params(window("10:00", "22:00").withBudget(BigDecimal.valueOf(30))), null);

        assertThat(eventIds(plan)).hasSize(1).doesNotContain("unknown");
        assertThat(plan.totalCost()).isEqualByComparingTo("20");
        assertThat(plan.stats().rejected()).containsEntry("unknownPrice", 1);
    }

    @Test
    void withoutBudgetUnknownPriceIsAllowedAndShownAsNoData() {
        DayPlan plan = planner.plan(build(ev("unknown", "12:00", "13:00").unknownPrice()), params(window("10:00", "22:00")), null);

        EventItem item = events(plan).getFirst();
        assertThat(item.price().text()).isEqualTo("brak danych o cenie");
        assertThat(item.price().min()).isNull();
        assertThat(item.price().isFree()).isNull(); // null zostaje null - nie false
        assertThat(item.warnings()).anySatisfy(w -> assertThat(w).startsWith("cena: brak danych"));
    }

    // ---------------------------------------------------------------- potrzeby, języki, grupy

    @Test
    void needsFalseExcludesNullWarnsTrueRaisesScore() {
        PlanParams wheelchair = params(window("10:00", "22:00").withNeeds(List.of("wheelchair")));
        DayPlan plan = planner.plan(build(
                ev("no", "11:00", "12:00").wheelchair(false),
                ev("unknown", "13:00", "14:00"),
                ev("yes", "16:00", "17:00").wheelchair(true)), wheelchair, null);

        assertThat(eventIds(plan)).containsExactly("unknown", "yes");
        assertThat(plan.stats().rejected()).containsEntry("needsNotMet", 1);
        EventItem unknown = events(plan).getFirst();
        EventItem yes = events(plan).getLast();
        assertThat(unknown.warnings()).contains("dostęp dla wózków: brak danych w źródle, warto zadzwonić do organizatora");
        assertThat(unknown.why()).doesNotContain("wózk");
        assertThat(yes.why()).contains("dostęp dla wózków: tak (wg źródła)");
        assertThat(yes.warnings()).noneSatisfy(w -> assertThat(w).contains("wózk"));
    }

    @Test
    void whenOnlyOneFitsTheConfirmedAccessibleEventWins() {
        PlanParams wheelchair = params(window("10:00", "22:00").withNeeds(List.of("wheelchair")).withMaxEvents(1));
        DayPlan plan = planner.plan(build(
                ev("unknown", "13:00", "14:00"),
                ev("yes", "13:00", "14:00").wheelchair(true)), wheelchair, null);

        assertThat(eventIds(plan)).containsExactly("yes");
    }

    @Test
    void strollerUsesStepFreeAndSlowsWalkingAndBuffer() {
        PlanParams stroller = params(window("10:00", "22:00").withNeeds(List.of("wózek dziecięcy")));
        DayPlan plan = planner.plan(build(
                ev("stairs", "11:00", "12:00").stepFree(false),
                ev("ok", "15:00", "16:00")), stroller, null);

        assertThat(eventIds(plan)).containsExactly("ok");
        assertThat(stroller.bufferMinutes()).isEqualTo(15);
        TravelItem travel = (TravelItem) plan.items().getFirst();
        assertThat(travel.mode()).isEqualTo(TravelEstimator.Mode.WALK);
        assertThat(travel.end()).isEqualTo(at("14:45")); // 15 min bufora
    }

    @Test
    void familyNeedExcludesConfirmedAdultOnlyEvents() {
        DayPlan plan = planner.plan(build(
                ev("adults", "11:00", "12:00").audience(new AudienceDto(18, false, null, List.of("dorosli"))),
                ev("kids", "15:00", "16:00").audience(new AudienceDto(null, true, null, List.of("dzieci")))),
                params(window("10:00", "22:00").withNeeds(List.of("family"))), null);

        assertThat(eventIds(plan)).containsExactly("kids");
        assertThat(events(plan).getFirst().why()).contains("dla dzieci/rodzin (wg źródła)");
    }

    @Test
    void preferredLanguageRaisesScoreAndUnknownLanguageWarns() {
        PlanRequest request = new PlanRequest(null, at("17:00"), at("21:00"), null, null, null, null, null,
                List.of("uk", "en"), null, null, 1);
        DayPlan plan = planner.plan(build(
                ev("polish", "18:00", "19:00").languages("pl"),
                ev("ukrainian", "18:00", "19:00").languages("uk", "pl")), params(request), null);

        assertThat(eventIds(plan)).containsExactly("ukrainian");
        assertThat(events(plan).getFirst().why()).contains("język: ukraiński");

        DayPlan unknown = planner.plan(build(ev("unknown-lang", "18:00", "19:00")), params(request), null);
        assertThat(events(unknown).getFirst().warnings()).contains("język wydarzenia: brak danych w źródle");
    }

    @Test
    void interestsMatchCategorySynonymsAndTitleWords() {
        PlanRequest request = window("17:00", "21:00").withInterests(List.of("koncert", "ceramika")).withMaxEvents(1);
        DayPlan byCategory = planner.plan(build(
                ev("meeting", "18:00", "19:00"),
                ev("music", "18:00", "19:00").category("muzyka")), params(request), null);
        assertThat(eventIds(byCategory)).containsExactly("music");
        assertThat(events(byCategory).getFirst().why()).startsWith("pasuje do: koncert");

        DayPlan byTitle = planner.plan(build(
                ev("meeting", "18:00", "19:00"),
                ev("clay", "18:00", "19:00").category("warsztaty").title("Warsztaty ceramiki")), params(request), null);
        assertThat(eventIds(byTitle)).containsExactly("clay");
    }

    @Test
    void registrationRequiredIsAWarningWithBookingLink() {
        DayPlan plan = planner.plan(build(ev("signup", "12:00", "13:00").registration("https://example.com/form")),
                params(window("10:00", "22:00")), null);

        EventItem item = events(plan).getFirst();
        assertThat(item.bookingUrl()).isEqualTo("https://example.com/form");
        assertThat(item.url()).isEqualTo("https://example.com/signup");
        assertThat(item.warnings()).contains("wymagane zapisy – link w bookingUrl");
    }

    @Test
    void withoutStartThereIsNoTravelToTheFirstEventAndNoDistanceLimit() {
        PlanParams noStart = params(window("10:00", "22:00"), null);
        DayPlan plan = planner.plan(build(ev("far", "12:00", "13:00").at(FAR)), noStart, null);

        assertThat(plan.items()).singleElement().isInstanceOf(EventItem.class);
        assertThat(noStart.maxDistanceKm()).isNull();
        assertThat(START).isNotNull();
    }

    // ---------------------------------------------------------------- pomocnicze

    static List<EventItem> events(DayPlan plan) {
        return plan.items().stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
    }

    static List<String> eventIds(DayPlan plan) {
        return events(plan).stream().map(EventItem::eventId).toList();
    }

    /** Elementy w kolejności czasu, bez nakładania się (koniec poprzedniego <= start następnego). */
    static void assertNoOverlaps(List<PlanItem> items) {
        for (int i = 1; i < items.size(); i++) {
            assertThat(items.get(i).start()).as("element %d zaczyna się po końcu poprzedniego", i)
                    .isAfterOrEqualTo(items.get(i - 1).end());
        }
    }

    /** Między wydarzeniami: koniec + dojazd + bufor <= start następnego. */
    static void assertBuffersRespected(List<PlanItem> items, int bufferMinutes) {
        EventItem previous = null;
        int travel = 0;
        for (PlanItem item : items) {
            if (item instanceof TravelItem t) {
                travel = t.minutes();
            } else if (item instanceof EventItem e) {
                if (previous != null) {
                    assertThat(previous.end().plusMinutes(travel + bufferMinutes)).isBeforeOrEqualTo(e.start());
                }
                previous = e;
                travel = 0;
            }
        }
    }
}
