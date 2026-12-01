package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanResponse.Alternative;
import pl.smartapp.backend.planner.PlanResponse.RainVariant;
import pl.smartapp.backend.weather.RainRisk;
import pl.smartapp.backend.weather.WeatherInfo;
import pl.smartapp.backend.weather.WeatherProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pl.smartapp.backend.planner.PlannerFixtures.CLOCK;
import static pl.smartapp.backend.planner.PlannerFixtures.FAR;
import static pl.smartapp.backend.planner.PlannerFixtures.WARSAW;
import static pl.smartapp.backend.planner.PlannerFixtures.build;
import static pl.smartapp.backend.planner.PlannerFixtures.ev;
import static pl.smartapp.backend.planner.PlannerFixtures.params;
import static pl.smartapp.backend.planner.PlannerFixtures.window;

/** Plan B: wariant pod dachem przy ryzyku deszczu (pogoda ze stuba) i zamienniki per wydarzenie. */
class WeatherPlanBTest {

    private static final WeatherInfo RAIN = new WeatherInfo("Prognoza: deszcz.", RainRisk.HIGH, "https://api.open-meteo.com/test");
    private static final WeatherInfo MAYBE = new WeatherInfo("Prognoza: może padać.", RainRisk.MEDIUM, "https://api.open-meteo.com/test");
    private static final WeatherInfo DRY = new WeatherInfo("Prognoza: sucho.", RainRisk.LOW, "https://api.open-meteo.com/test");

    private final DayPlanner planner = new DayPlanner();

    @Test
    void rainRiskAddsIndoorOnlyVariant() {
        DayPlan plan = planner.plan(build(
                ev("walk", "12:00", "13:30").category("spacer").indoor(false),
                ev("museum", "14:30", "15:30").indoor(true),
                ev("unknown", "16:30", "17:30")), params(window("11:00", "20:00")), RAIN);

        RainVariant rain = plan.planB().rainVariant();
        assertThat(rain).isNotNull();
        assertThat(rain.indoorConfirmed()).isTrue();
        assertThat(ids(rain.items())).containsExactly("museum");
        assertThat(rain.reason()).contains("duże ryzyko deszczu");
        // w głównym planie wydarzenie plenerowe przy deszczu ma ostrzeżenie
        assertThat(DayPlannerTest.events(plan)).filteredOn(e -> e.eventId().equals("walk"))
                .allSatisfy(e -> assertThat(e.warnings()).contains("na zewnątrz (wg źródła), a prognoza zapowiada opady"));
    }

    @Test
    void withoutConfirmedIndoorTheVariantUsesNotOutdoorEventsWithWarning() {
        DayPlan plan = planner.plan(build(
                ev("walk", "12:00", "13:30").category("spacer").indoor(false),
                ev("unknown", "16:30", "17:30")), params(window("11:00", "20:00")), MAYBE);

        RainVariant rain = plan.planB().rainVariant();
        assertThat(rain.indoorConfirmed()).isFalse();
        assertThat(ids(rain.items())).containsExactly("unknown");
        assertThat(rain.reason()).contains("średnie ryzyko").contains("brak danych, czy pod dachem");
        EventItem unknown = (EventItem) rain.items().stream().filter(EventItem.class::isInstance).findFirst().orElseThrow();
        assertThat(unknown.warnings()).contains("brak danych, czy pod dachem");
    }

    @Test
    void lowRiskOrNoForecastMeansNoRainVariant() {
        List<pl.smartapp.backend.events.dto.EventDto> data = build(ev("walk", "12:00", "13:30").indoor(false));

        assertThat(planner.plan(data, params(window("11:00", "20:00")), DRY).planB().rainVariant()).isNull();
        DayPlan noWeather = planner.plan(data, params(window("11:00", "20:00")), null);
        assertThat(noWeather.planB().rainVariant()).isNull();
        assertThat(noWeather.weather()).isNull();
        assertThat(DayPlannerTest.eventIds(noWeather)).containsExactly("walk"); // plan liczony bez pogody
    }

    @Test
    void planAlreadyIndoorNeedsNoRainVariant() {
        DayPlan plan = planner.plan(build(ev("museum", "12:00", "13:00").indoor(true)), params(window("11:00", "20:00")), RAIN);
        assertThat(plan.planB().rainVariant()).isNull();
    }

    @Test
    void indoorOnlyRequestFallsBackToNotOutdoorWithMessage() {
        DayPlan plan = planner.plan(build(
                ev("walk", "12:00", "13:30").indoor(false),
                ev("unknown", "16:30", "17:30")), params(window("11:00", "20:00").withIndoorOnly(true)), null);

        assertThat(DayPlannerTest.eventIds(plan)).containsExactly("unknown");
        assertThat(plan.message()).contains("nie jest w źródle potwierdzone jako pod dachem");
        assertThat(plan.stats().rejected()).containsEntry("notIndoor", 1);
    }

    @Test
    void replacementsFitTheSameSlotAndPreferIndoor() {
        DayPlan plan = planner.plan(build(
                ev("a", "12:00", "13:00").category("muzyka"),
                ev("alt-outdoor", "12:00", "13:00").indoor(false),
                ev("alt-indoor", "12:15", "13:00").indoor(true),
                ev("alt-too-late", "15:30", "16:30"),       // koliduje z "b"
                ev("b", "15:00", "16:00").category("muzyka")),
                params(window("11:00", "17:00").withInterests(List.of("muzyka"))), null);

        assertThat(DayPlannerTest.eventIds(plan)).containsExactly("a", "b");
        List<Alternative> forA = plan.planB().replacements().stream()
                .filter(r -> r.forEventId().equals("a")).findFirst().orElseThrow().alternatives();
        assertThat(forA).extracting(Alternative::eventId).containsExactly("alt-indoor", "alt-outdoor");
        assertThat(forA.getFirst().url()).isEqualTo("https://example.com/alt-indoor");
    }

    @Test
    void weatherFailureInServiceGivesPlanWithoutWeather() {
        EventQueryService events = mock(EventQueryService.class);
        when(events.search(any())).thenReturn(List.of(
                new EventSearchResultDto(ev("x", "12:00", "13:00").at(FAR).build(), null, false)));
        WeatherProvider broken = (from, to) -> {
            throw new IllegalStateException("awaria");
        };
        PlanService service = new PlanService(events, new DistrictResolver(new DistrictCatalog()), broken, CLOCK, WARSAW);

        PlanResponse response = service.plan(window("11:00", "20:00"));

        assertThat(response.weather()).isNull();
        assertThat(response.items()).isNotEmpty();
    }

    private static List<String> ids(List<PlanItem> items) {
        return items.stream().filter(EventItem.class::isInstance).map(i -> ((EventItem) i).eventId()).toList();
    }
}
