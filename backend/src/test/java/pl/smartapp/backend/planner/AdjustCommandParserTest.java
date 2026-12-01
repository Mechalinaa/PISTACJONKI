package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pl.smartapp.backend.planner.DayPlan.ScheduledEvent;
import pl.smartapp.backend.planner.PlanResponse.PlanB;
import pl.smartapp.backend.planner.PlanResponse.PlanStats;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pl.smartapp.backend.planner.PlannerFixtures.START;
import static pl.smartapp.backend.planner.PlannerFixtures.WARSAW;
import static pl.smartapp.backend.planner.PlannerFixtures.at;

/** Polecenia /api/plans/adjust - każde obsługiwane i nieznane. Kontekst: plan z 3 wydarzeniami. */
class AdjustCommandParserTest {

    private final AdjustCommandParser parser = new AdjustCommandParser(WARSAW);

    /** Znormalizowane żądanie 12:00-21:00 ze startem we Wrzeszczu (jak pole "request" z odpowiedzi). */
    private static PlanRequest request() {
        return PlannerFixtures.normalizer().normalize(PlannerFixtures.window("12:00", "21:00"), START).request();
    }

    private static DayPlan plan(ScheduledEvent... events) {
        return new DayPlan(List.of(), new PlanB(List.of(), null), null,
                new PlanStats(0, 0, events.length, Map.of(), false), "", Arrays.asList(events));
    }

    private static ScheduledEvent event(String id, String title, double km, Integer cost) {
        ZonedDateTime start = at("13:00").atZoneSameInstant(WARSAW);
        return new ScheduledEvent(id, title, start, start.plusHours(1), km, cost == null ? null : BigDecimal.valueOf(cost), null);
    }

    private static final DayPlan THREE = plan(
            event("gak-1", "Koncert jazzowy w Plamie", 4.2, 30),
            event("gak-2", "Warsztaty ceramiki", 1.5, 0),
            event("gak-3", "Spotkanie autorskie", 2.0, null));

    @ParameterizedTest
    @ValueSource(strings = {"bliżej", "Coś bliżej", "BLIZEJ"})
    void closerHalvesTheDistanceOfTheFarthestEvent(String command) {
        PlanRequest changed = parser.apply(request(), command, THREE);
        assertThat(changed.maxDistanceKm()).isEqualTo(2.1); // min(10, 4,2) x 0,5
    }

    @Test
    void closerNeverGoesBelowOneKilometre() {
        PlanRequest changed = parser.apply(request().withMaxDistanceKm(1.2), "bliżej", THREE);
        assertThat(changed.maxDistanceKm()).isEqualTo(1.0);
    }

    @Test
    void closerWithoutStartIsRejected() {
        PlanRequest noStart = PlannerFixtures.normalizer().normalize(PlannerFixtures.window("12:00", "21:00"), null).request();
        assertThatThrownBy(() -> parser.apply(noStart, "bliżej", THREE)).hasMessageContaining("Bez punktu startu");
    }

    @Test
    void noEveningEndsAtSix() {
        assertThat(parser.apply(request(), "bez wieczoru", THREE).to()).isEqualTo(at("18:00"));
        PlanRequest evening = request().withFrom(at("17:45"));
        assertThatThrownBy(() -> parser.apply(evening, "bez wieczoru", THREE))
                .isInstanceOf(PlanValidationException.class)
                .hasMessageContaining("zaczyna się wieczorem");
    }

    @Test
    void shorterMeansOneEventLessOrShorterWindow() {
        assertThat(parser.apply(request(), "krócej", THREE).maxEvents()).isEqualTo(2);
        assertThat(parser.apply(request(), "mniej", plan(event("a", "A", 1, 0))).to()).isEqualTo(at("19:00"));
    }

    @Test
    void cheaperHalvesBudgetOrCurrentCost() {
        assertThat(parser.apply(request().withBudget(BigDecimal.valueOf(45)), "taniej", THREE).budget()).isEqualByComparingTo("22");
        assertThat(parser.apply(request(), "taniej", THREE).budget()).isEqualByComparingTo("15"); // plan kosztuje 30
    }

    @ParameterizedTest
    @ValueSource(strings = {"za darmo", "darmowe", "bez pieniędzy"})
    void freeMeansBudgetZero(String command) {
        assertThat(parser.apply(request(), command, THREE).budget()).isEqualByComparingTo("0");
    }

    @Test
    void indoorRequiresRoof() {
        assertThat(parser.apply(request(), "pod dachem", THREE).indoorOnly()).isTrue();
    }

    @Test
    void laterAndFromHourMoveTheStart() {
        assertThat(parser.apply(request(), "później", THREE).from()).isEqualTo(at("13:00"));
        assertThat(parser.apply(request(), "od 17", THREE).from()).isEqualTo(at("17:00"));
        assertThat(parser.apply(request(), "od 17:30", THREE).from()).isEqualTo(at("17:30"));
        assertThat(parser.apply(request(), "od godziny 15", THREE).from()).isEqualTo(at("15:00"));
        assertThatThrownBy(() -> parser.apply(request(), "od 21", THREE)).hasMessageContaining("nie zostaje czasu");
        assertThatThrownBy(() -> parser.apply(request(), "od 25", THREE)).hasMessageContaining("0–23");
    }

    @Test
    void withoutTitleFragmentExcludesMatchingEvents() {
        // polska odmiana: "koncertu jazzowego" pasuje do "Koncert jazzowy"
        assertThat(parser.apply(request(), "bez tego koncertu jazzowego", THREE).excludeEventIds()).containsExactly("gak-1");
        assertThat(parser.apply(request(), "bez warsztatów", THREE).excludeEventIds()).containsExactly("gak-2");
        assertThat(parser.apply(request(), "bez gak-3", THREE).excludeEventIds()).containsExactly("gak-3");
    }

    @Test
    void withoutUnknownFragmentIsRejectedWithPlanIds() {
        assertThatThrownBy(() -> parser.apply(request(), "bez opery", THREE))
                .isInstanceOf(PlanValidationException.class)
                .hasMessageContaining("W planie nie ma wydarzenia pasującego do „opery”")
                .satisfies(e -> assertThat(((PlanValidationException) e).properties())
                        .containsEntry("planEventIds", List.of("gak-1", "gak-2", "gak-3")));
    }

    @Test
    void replaceByIdAddsItToExcludedKeepingPreviousOnes() {
        PlanRequest withExcluded = request().withExcludeEventIds(List.of("old-1"));
        assertThat(parser.apply(withExcluded, "zamień gak-3", THREE).excludeEventIds()).containsExactly("old-1", "gak-3");
        // id spoza planu też trafia do wykluczeń (np. agent zna id z wcześniejszego planu)
        assertThat(parser.apply(request(), "zamień trojmiasto-99", THREE).excludeEventIds()).containsExactly("trojmiasto-99");
    }

    @Test
    void unknownCommandListsSupportedOnes() {
        assertThatThrownBy(() -> parser.apply(request(), "zrób coś fajnego", THREE))
                .isInstanceOf(PlanValidationException.class)
                .hasMessageContaining("Nie znam polecenia „zrób coś fajnego”")
                .satisfies(e -> {
                    PlanValidationException ex = (PlanValidationException) e;
                    assertThat(ex.code()).isEqualTo("UNKNOWN_COMMAND");
                    assertThat(ex.properties()).containsEntry("supportedCommands", AdjustCommandParser.SUPPORTED);
                });
    }
}
