package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.planner.PlanResponse.Adjustment;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.smartapp.backend.planner.PlannerFixtures.FAR;
import static pl.smartapp.backend.planner.PlannerFixtures.build;
import static pl.smartapp.backend.planner.PlannerFixtures.ev;
import static pl.smartapp.backend.planner.PlannerFixtures.params;
import static pl.smartapp.backend.planner.PlannerFixtures.window;

/** Warianty do przycisków: tylko takie, które coś zmienią. */
class AdjustmentSuggesterTest {

    private final DayPlanner planner = new DayPlanner();

    private List<String> commands(PlanParams params, PlannerFixtures.Ev... events) {
        DayPlan plan = planner.plan(build(events), params, null);
        return AdjustmentSuggester.suggest(params, plan).stream().map(Adjustment::command).toList();
    }

    @Test
    void eveningPaidFarPlanGetsAllGlobalVariants() {
        PlanParams params = params(window("12:00", "22:00"));
        List<String> commands = commands(params,
                ev("far", "14:00", "15:00").at(FAR).paid(20),
                ev("evening", "19:00", "20:00"));

        assertThat(commands).containsSubsequence("bliżej", "bez wieczoru", "krócej", "taniej", "za darmo", "pod dachem", "później")
                .contains("zamień far", "zamień evening");
    }

    @Test
    void onlyVariantsThatChangeSomething() {
        // jedno darmowe wydarzenie blisko, kończy się przed 18, potwierdzone pod dachem, krótkie okno
        PlanParams params = params(window("12:00", "14:00"));
        List<String> commands = commands(params, ev("near", "12:30", "13:30").indoor(true));

        assertThat(commands).containsExactly("zamień near");
    }

    @Test
    void freeIsNotOfferedWhenBudgetIsAlreadyZero() {
        PlanParams params = params(window("12:00", "22:00").withBudget(BigDecimal.ZERO));
        assertThat(commands(params, ev("free", "13:00", "14:00"))).doesNotContain("za darmo", "taniej");
    }

    @Test
    void emptyPlanHasNoAdjustments() {
        PlanParams params = params(window("12:00", "22:00"));
        assertThat(commands(params)).isEmpty();
    }

    @Test
    void longTitlesAreShortenedForButtons() {
        assertThat(AdjustmentSuggester.shorten("Tuwim. Zróbmy razem bajkę | warsztaty familijne dla całej rodziny"))
                .isEqualTo("Tuwim. Zróbmy razem bajkę | warsztaty…");
    }
}
