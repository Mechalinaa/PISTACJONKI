package pl.smartapp.backend.planner;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.weather.Forecast;
import pl.smartapp.backend.weather.HourlyWeather;
import pl.smartapp.backend.weather.WeatherProvider;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cztery persony z zadania na PRAWDZIWYCH danych demo (data/events_gak.json + events_trojmiasto.json, 1-8.12.2026),
 * bez bazy. Sprawdza niezmienniki (link do źródła, współrzędne, brak nakładania) i zapisuje skrócone plany
 * do target/persona-plans.json - przykłady do raportu i docs/PLANS_API.md.
 * Zegar: wt 1.12.2026 08:00. U Nowaków prognoza ze stuba: deszcz (80%).
 */
class PlannerPersonasDemoTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T07:00:00Z"), ZoneId.of("UTC"));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static List<EventDto> demo;
    private static final Map<String, Object> OUTPUT = new LinkedHashMap<>();

    @BeforeAll
    static void load() {
        demo = InMemoryEvents.load("../data/events_gak.json", "../data/events_trojmiasto.json");
    }

    private static PlanService service(boolean rain) {
        WeatherProvider weather = rain ? PlannerPersonasDemoTest::rain : (from, to) -> Optional.empty();
        return new PlanService(InMemoryEvents.of(demo), new DistrictResolver(new DistrictCatalog()), weather, CLOCK, WARSAW);
    }

    private static Optional<Forecast> rain(LocalDateTime from, LocalDateTime to) {
        List<HourlyWeather> hours = new ArrayList<>();
        for (LocalDateTime t = from.withMinute(0); t.isBefore(to); t = t.plusHours(1)) {
            hours.add(new HourlyWeather(t, 80, 1.2, 5.0));
        }
        return Optional.of(new Forecast(hours, "https://api.open-meteo.com/v1/forecast?stub"));
    }

    private static PlanRequest request(String district, String from, String to) {
        return new PlanRequest(new StartPoint(district, null, null), OffsetDateTime.parse(from), OffsetDateTime.parse(to),
                null, null, null, null, null, null, null, null, null);
    }

    @Test
    void krystynaOruniaAfternoonWithCane() {
        PlanRequest r = request("Orunia", "2026-12-01T13:00:00+01:00", "2026-12-01T19:00:00+01:00")
                .withNeeds(List.of("slowWalk")).withBudget(BigDecimal.valueOf(20));
        r = new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), r.lang(), "seniorzy", r.indoorOnly(), r.maxEvents());
        check("Krystyna (Orunia, laska, do 20 zł, wt 13-19)", service(false).plan(r));
    }

    @Test
    void kubaWrzeszczFreeEvening() {
        PlanRequest r = request("Wrzeszcz", "2026-12-01T17:00:00+01:00", "2026-12-02T00:00:00+01:00")
                .withBudget(BigDecimal.ZERO).withInterests(List.of("muzyka", "koncert", "film"));
        check("Kuba (Wrzeszcz, 0 zł, wt od 17)", service(false).plan(r));
    }

    @Test
    void nowakFamilyMorenaRainySaturday() {
        PlanRequest r = request("Morena", "2026-12-05T10:00:00+01:00", "2026-12-05T20:00:00+01:00")
                .withNeeds(List.of("family", "stroller"));
        r = new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), r.lang(), "dzieci", r.indoorOnly(), r.maxEvents());
        check("Nowakowie (Morena, wózek, dzieci 4 i 9, sobota 10-20, deszcz)", service(true).plan(r));
    }

    @Test
    void olenaPrzymorzeMeetPeople() {
        PlanRequest r = request("Przymorze", "2026-12-06T12:00:00+01:00", "2026-12-06T20:00:00+01:00")
                .withInterests(List.of("spotkanie", "warsztaty"));
        r = new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), List.of("uk", "en"), r.audience(), r.indoorOnly(), r.maxEvents());
        check("Olena (Przymorze, UK/EN, poznać ludzi, nd 12-20)", service(false).plan(r));
    }

    private static void check(String persona, PlanResponse plan) {
        List<PlanItem> items = plan.items();
        for (int i = 1; i < items.size(); i++) {
            assertThat(items.get(i).start()).isAfterOrEqualTo(items.get(i - 1).end());
        }
        List<EventItem> events = items.stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
        assertThat(events).allSatisfy(e -> {
            assertThat(e.url()).startsWith("https://");
            assertThat(e.venue().lat()).isNotNull();
        });
        assertThat(plan.message()).isNotBlank();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("request", Map.of("start", plan.request().start() == null ? "-" : plan.request().start().district(),
                "from", plan.request().from().toString(), "to", plan.request().to().toString()));
        summary.put("message", plan.message());
        List<Object> compact = new ArrayList<>();
        for (PlanItem item : items) {
            String time = item.start().toLocalTime() + "–" + item.end().toLocalTime();
            switch (item) {
                case EventItem e -> compact.add(Map.of("event", time + " " + e.eventId() + " | " + e.title(),
                        "place", e.venue().name(), "price", e.price().text(), "why", e.why(), "warnings", e.warnings(),
                        "url", e.url()));
                case TravelItem t -> compact.add(Map.of("travel", time + " " + t.mode().value() + " " + t.minutes() + " min, "
                        + t.distanceKm() + " km (szacunek)"));
                case BreakItem b -> compact.add(Map.of("break", time + " " + b.minutes() + " min – " + b.reason()));
            }
        }
        summary.put("items", compact);
        summary.put("planB", Map.of(
                "replacements", plan.planB().replacements().stream()
                        .map(rep -> rep.forEventId() + " -> " + rep.alternatives().stream().map(a -> a.eventId()).toList()).toList(),
                "rainVariant", plan.planB().rainVariant() == null ? "brak" : plan.planB().rainVariant().reason() + " "
                        + plan.planB().rainVariant().items().stream().filter(EventItem.class::isInstance)
                        .map(i -> ((EventItem) i).eventId()).toList()));
        summary.put("weather", plan.weather() == null ? "null" : plan.weather().rainRisk().value());
        summary.put("stats", plan.stats());
        summary.put("adjustments", plan.adjustments().stream().map(PlanResponse.Adjustment::command).toList());
        synchronized (OUTPUT) {
            OUTPUT.put(persona, summary);
            JSON.writerWithDefaultPrettyPrinter().writeValue(new File("target/persona-plans.json"), OUTPUT);
        }
    }
}
