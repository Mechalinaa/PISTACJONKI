package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.EventScorer.Candidate;
import pl.smartapp.backend.planner.EventScorer.Evaluation;
import pl.smartapp.backend.planner.EventScorer.IndoorMode;
import pl.smartapp.backend.planner.EventScorer.Rejected;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlannerFixtures.Ev;
import pl.smartapp.backend.weather.RainRisk;
import pl.smartapp.backend.weather.WeatherInfo;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.smartapp.backend.planner.PlannerFixtures.at;
import static pl.smartapp.backend.planner.PlannerFixtures.build;
import static pl.smartapp.backend.planner.PlannerFixtures.ev;
import static pl.smartapp.backend.planner.PlannerFixtures.params;
import static pl.smartapp.backend.planner.PlannerFixtures.window;

/**
 * Wystawy z godzinami otwarcia (openingHours, EVENT_SCHEMA v4): timeKnown=false, ale można je odwiedzić o dowolnej
 * porze w godzinach otwarcia - planner układa wizytę o elastycznej porze. Dzień planu: wt 1.12.2026 (PlannerFixtures.DAY).
 */
class OpeningHoursPlannerTest {

    private final DayPlanner planner = new DayPlanner();

    /** Wystawa trwająca cały listopad i grudzień (start/end = cały okres, jak w danych scraperów). */
    private static Ev exhibition(String id) {
        return ev(id, "2026-11-01T00:00:00+01:00", "2026-12-31T23:59:00+01:00").category("wystawa").title("Wystawa " + id);
    }

    private static Evaluation evaluate(PlanRequest request, Ev event) {
        return new EventScorer(params(request), IndoorMode.ANY, false).evaluate(event.build());
    }

    private static List<EventItem> events(List<PlanItem> items) {
        return items.stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
    }

    @Test
    void exhibitionWithOpeningHoursIsAFlexibleVisitWithinOpeningHours() {
        DayPlan plan = planner.plan(build(exhibition("muzeum").openingHours("10:00", "17:00")),
                params(window("12:00", "20:00")), null);

        EventItem visit = events(plan.items()).getFirst();
        assertThat(visit.flexible()).isTrue();
        assertThat(visit.endEstimated()).isFalse();
        assertThat(visit.start()).isAfterOrEqualTo(at("12:00"));
        assertThat(visit.end()).isBeforeOrEqualTo(at("17:00"));
        assertThat(Duration.between(visit.start(), visit.end()).toMinutes()).isEqualTo(EventScorer.FLEXIBLE_VISIT_EXHIBITION_MIN);
        // eventStart/eventEnd = godziny otwarcia tego dnia ze źródła (nie sztuczne 00:00 początku wystawy)
        assertThat(visit.eventStart()).isEqualTo(at("10:00"));
        assertThat(visit.eventEnd()).isEqualTo(at("17:00"));
        assertThat(visit.openingHours()).isNotNull();
        assertThat(visit.openingHours().from()).isEqualTo("10:00");
        // szacunek wyraźnie oznaczony; days=null -> "sprawdź, czy tego dnia otwarte"
        assertThat(visit.warnings()).contains("godziny otwarcia wg źródła: 10:00–17:00; czas wizyty przyjęto ok. 75 min (szacunek)",
                EventScorer.WARN_OPENING_DAYS_UNKNOWN);
        assertThat(plan.stats().rejected()).doesNotContainKey("unknownTime");
    }

    @Test
    void dayOfWeekMustBeInDaysWhenSourceGivesThem() {
        // 1.12.2026 to wtorek
        Evaluation closedOnTuesday = evaluate(window("10:00", "20:00"),
                exhibition("pon-pt-bez-wt").openingHours("12:00", "18:00", "mon", "wed", "thu", "fri"));
        assertThat(closedOnTuesday).isInstanceOf(Rejected.class);
        assertThat(((Rejected) closedOnTuesday).reason()).isEqualTo("outsideWindow");

        Evaluation openOnTuesday = evaluate(window("10:00", "20:00"),
                exhibition("wt-nd").openingHours("12:00", "18:00", "tue", "wed", "thu", "fri", "sat", "sun"));
        assertThat(openOnTuesday).isInstanceOf(Candidate.class);
        assertThat(((Candidate) openOnTuesday).warnings()).doesNotContain(EventScorer.WARN_OPENING_DAYS_UNKNOWN);
        assertThat(OpeningWindow.openOn(new EventDto.OpeningHoursDto("10:00", "17:00", List.of("sat", "sun"), null),
                java.time.LocalDate.of(2026, 12, 5))).isTrue(); // sobota
    }

    @Test
    void exhibitionOutsideItsPeriodOrOpeningHoursIsOutsideWindow() {
        Ev notYetOpen = ev("od-jutra", "2026-12-02T00:00:00+01:00", "2026-12-31T23:59:00+01:00").category("wystawa")
                .openingHours("10:00", "17:00");
        assertThat(((Rejected) evaluate(window("10:00", "20:00"), notYetOpen)).reason()).isEqualTo("outsideWindow");
        // okno po zamknięciu i okno, w którym zostaje < 30 min
        assertThat(((Rejected) evaluate(window("18:00", "22:00"), exhibition("a").openingHours("10:00", "17:00"))).reason())
                .isEqualTo("outsideWindow");
        assertThat(((Rejected) evaluate(window("16:40", "22:00"), exhibition("b").openingHours("10:00", "17:00"))).reason())
                .isEqualTo("outsideWindow");
    }

    @Test
    void dateOnlyEventWithoutOpeningHoursIsStillUnknownTime() {
        assertThat(((Rejected) evaluate(window("10:00", "20:00"), exhibition("bez-godzin").dateOnly())).reason())
                .isEqualTo("unknownTime");
        // niepoprawne godziny (from >= to) traktujemy jak brak godzin otwarcia
        assertThat(((Rejected) evaluate(window("10:00", "20:00"), exhibition("zle").openingHours("18:00", "10:00"))).reason())
                .isEqualTo("unknownTime");
    }

    @Test
    void openUntilMidnight() {
        Candidate late = (Candidate) evaluate(window("20:00", "23:59"), exhibition("noc").openingHours("18:00", "24:00"));
        assertThat(late.opening().close()).isEqualTo(at("2026-12-02T00:00:00+01:00").atZoneSameInstant(PlannerFixtures.WARSAW));
        assertThat(late.warnings()).anyMatch(w -> w.startsWith("godziny otwarcia wg źródła: 18:00–24:00"));
    }

    @Test
    void indoorExhibitionIsARainReplacementAndPartOfRainVariant() {
        // Osoba chce spaceru (plener), prognoza: deszcz. Plan główny zostaje przy spacerze, a wystawa pod dachem
        // w godzinach otwarcia jest jego zamiennikiem i trafia do wariantu na deszcz.
        WeatherInfo rain = new WeatherInfo("Prognoza: deszcz", RainRisk.HIGH, "https://example.com/pogoda");
        DayPlan plan = planner.plan(build(
                        ev("spacer", "13:00", "14:30").category("spacer").indoor(false),
                        exhibition("muzeum").openingHours("10:00", "17:00").indoor(true)),
                params(window("12:00", "16:00").withMaxEvents(1).withInterests(List.of("spacer"))), rain);

        assertThat(plan.scheduled()).extracting(DayPlan.ScheduledEvent::eventId).containsExactly("spacer");
        assertThat(plan.planB().replacements()).anySatisfy(r -> {
            assertThat(r.forEventId()).isEqualTo("spacer");
            assertThat(r.alternatives()).extracting(PlanResponse.Alternative::eventId).contains("muzeum");
        });
        assertThat(plan.planB().rainVariant()).isNotNull();
        assertThat(events(plan.planB().rainVariant().items())).extracting(EventItem::eventId).containsExactly("muzeum");
    }
}
