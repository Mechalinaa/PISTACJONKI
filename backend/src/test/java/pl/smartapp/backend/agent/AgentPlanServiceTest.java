package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.agent.AgentPlanDtos.Item;
import pl.smartapp.backend.agent.AgentPlanDtos.PlanResponse;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.planner.InMemoryEvents;
import pl.smartapp.backend.planner.PlanService;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Narzędzie make_plan bez bazy: dane z mock_events.json w pamięci, "teraz" = wt 2026-12-01 12:00 w Warszawie.
 */
class AgentPlanServiceTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock NOON = Clock.fixed(Instant.parse("2026-12-01T11:00:00Z"), ZoneId.of("UTC"));
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AgentPlanService service = service();

    @Test
    void kubaFreeMusicEveningInWrzeszcz() {
        // Wykład (mock-006) kończy się 19:45, jam session (mock-007) zaczyna 20:00 ok. 1,6 km dalej:
        // komunikacją ~14 min + bufor 10 min = nie zdąży, więc w planie jest jedno z nich - muzyka (zainteresowanie).
        PlanResponse response = service.plan(params("""
                {"district":"Wrzeszcz","date":"today","fromHour":"17:30","toHour":"24","budget":"0","interests":"muzyka"}"""));

        List<Item> events = response.items().stream().filter(i -> i.type().equals("event")).toList();
        assertThat(events).extracting(Item::id).containsExactly("mock-007");
        assertThat(events).allSatisfy(e -> {
            assertThat(e.price()).isEqualTo("bezpłatne");
            assertThat(e.url()).startsWith("https://");
        });
        assertThat(events.getFirst().travel()).matches("ok\\. \\d+ min (pieszo|komunikacją) \\(szacunek\\)");
        assertThat(response.spoken())
                .startsWith("Plan na wtorek 1 grudnia, start: Wrzeszcz – 1 punkt.")
                .contains("O 20:00 „Jam session – otwarta scena” (Klub studencki we Wrzeszczu, bezpłatne).")
                .contains("Czasy dojazdu są szacunkowe");
        assertThat(response.mapPayload().stops()).hasSize(1);
        assertThat(response.mapPayload().start().label()).isEqualTo("Wrzeszcz");
        assertThat(response.nextParams().fromHour()).isEqualTo("17:30");
        assertThat(response.nextParams().toHour()).isEqualTo("24");
        assertThat(response.nextParams().budget()).isEqualByComparingTo("0");
        assertThat(response.weather()).contains("Prognozy pogody na ten termin nie mam");
        assertThat(response.note()).contains("Nie dopowiadaj");
    }

    @Test
    void commandChangesThePlan() {
        PlanResponse response = service.plan(params("""
                {"district":"Wrzeszcz","fromHour":"12","command":"bez wieczoru"}"""));

        assertThat(response.nextParams().toHour()).isEqualTo("18:00");
        assertThat(response.items()).filteredOn(i -> i.type().equals("event"))
                .allSatisfy(i -> assertThat(i.time().substring(6, 11)).isLessThanOrEqualTo("18:00"));
    }

    @Test
    void unknownDistrictAsksDidYouMean() {
        PlanResponse response = service.plan(params("{\"district\":\"Zaspie\"}"));

        assertThat(response.didYouMean()).contains("Zaspa");
        assertThat(response.items()).isEmpty();
        assertThat(response.spoken()).contains("czy chodzi o: Zaspa");
    }

    @Test
    void acceptsListsAsArraysOrTextAndNumbersAsJsonNumbers() {
        AgentPlanParams parsed = params("""
                {"district":"Orunia","fromHour":14,"toHour":19,"budget":20,"needs":["laska"],
                 "interests":"spacer, spotkanie","excludeEventIds":["mock-999"]}""");

        assertThat(parsed.fromHour()).isEqualTo("14");
        assertThat(AgentPlanService.list(parsed.interests())).containsExactly("spacer", "spotkanie");
        assertThat(AgentPlanService.list(parsed.needs())).containsExactly("laska");

        PlanResponse response = service.plan(parsed);
        assertThat(response.nextParams().needs()).isEqualTo("slowWalk");
        assertThat(response.nextParams().excludeEventIds()).isEqualTo("mock-999");
        assertThat(response.items()).isNotEmpty();
    }

    @Test
    void invalidParameterIsA400WithSentenceForTheModel() {
        assertThatThrownBy(() -> service.plan(params("{\"fromHour\":\"20\",\"toHour\":\"18\"}")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getBody().getDetail()).contains("from musi być wcześniej niż to"));
        assertThatThrownBy(() -> service.plan(params("{\"needs\":\"jetpack\"}")))
                .satisfies(e -> assertThat(((ApiException) e).getBody().getDetail()).contains("Nieznane needs"));
    }

    // ---------------------------------------------------------------- pomocnicze

    private static AgentPlanService service() {
        DistrictResolver districts = new DistrictResolver(new DistrictCatalog());
        PlanService plans = new PlanService(InMemoryEvents.of(InMemoryEvents.load("../data/mock_events.json")),
                districts, (from, to) -> Optional.empty(), NOON, WARSAW);
        return new AgentPlanService(plans, new AgentQueryParser(NOON, WARSAW, districts), districts, NOON);
    }

    private static AgentPlanParams params(String json) {
        return JSON.readValue(json, AgentPlanParams.class);
    }
}
