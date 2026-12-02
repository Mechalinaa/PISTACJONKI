package pl.smartapp.backend.planner;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.DedupedEvents;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.weather.Forecast;
import pl.smartapp.backend.weather.HourlyWeather;
import pl.smartapp.backend.weather.WeatherProvider;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cztery persony na migawce danych z 2.12.2026 (2-9.12, po audycie etykiet i godzin: grupy z tekstu, tagi pochodzenia,
 * openingHours). Duplikaty pominięte tak jak w bazie (DedupedEvents = EventDeduplicator). Zegar: śr 2.12.2026 07:00.
 * Asercje po właściwościach (grupy, język, godziny otwarcia), nie po konkretnych tytułach - poza Let's talk, które
 * jest powodem testu Oleny.
 */
class PlannerPersonasCurrentDataTest {

    static final String DATA = "src/test/resources/fixtures/data-2026-12-02/";
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T06:00:00Z"), ZoneId.of("UTC"));
    private static List<EventDto> data;
    private static Map<String, EventDto> byId;

    @BeforeAll
    static void load() {
        List<EventDto> all = InMemoryEvents.load(DATA + "events_gak.json", DATA + "events_trojmiasto.json", DATA + "events_wbp.json");
        data = DedupedEvents.withoutDuplicates(all);
        byId = all.stream().collect(Collectors.toMap(EventDto::id, Function.identity(), (a, b) -> a));
        assertThat(data).anySatisfy(e -> assertThat(e.openingHours()).isNotNull());
    }

    private static PlanResponse plan(PlanRequest request, boolean rain) {
        WeatherProvider weather = rain ? PlannerPersonasCurrentDataTest::rain : (f, t) -> Optional.empty();
        return new PlanService(InMemoryEvents.of(data), new DistrictResolver(new DistrictCatalog()), weather, CLOCK, WARSAW)
                .plan(request);
    }

    private static Optional<Forecast> rain(LocalDateTime from, LocalDateTime to) {
        List<HourlyWeather> hours = new ArrayList<>();
        for (LocalDateTime t = from.withMinute(0); t.isBefore(to); t = t.plusHours(1)) {
            hours.add(new HourlyWeather(t, 80, 1.2, 5.0));
        }
        return Optional.of(new Forecast(hours, "https://api.open-meteo.com/v1/forecast?stub"));
    }

    private static PlanRequest request(String district, String from, String to, BigDecimal budget, List<String> interests,
                                       List<String> needs, List<String> lang, String audience) {
        return new PlanRequest(new StartPoint(district, null, null), OffsetDateTime.parse(from), OffsetDateTime.parse(to),
                budget, interests, needs, null, null, lang, audience, null, null);
    }

    private static PlanRequest krystyna(String from, String to) {
        return request("Orunia", from, to, BigDecimal.valueOf(20), null, List.of("slowWalk"), null, "seniorzy");
    }

    private static PlanRequest kuba(String from, String to) {
        return request("Wrzeszcz", from, to, BigDecimal.ZERO, List.of("muzyka", "koncert", "film"), null, null, null);
    }

    private static PlanRequest nowakowie(String from, String to) {
        return request("Morena", from, to, null, null, List.of("family", "stroller"), null, "dzieci");
    }

    private static PlanRequest olena(String from, String to) {
        return request("Przymorze", from, to, null, List.of("spotkanie", "warsztaty"), null, List.of("uk", "en"), null);
    }

    private static List<EventItem> items(List<PlanItem> items) {
        return items.stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
    }

    private static List<EventDto> events(List<PlanItem> items) {
        return items(items).stream().map(e -> byId.get(e.eventId())).toList();
    }

    private static List<EventDto> alternatives(PlanResponse plan) {
        return plan.planB().replacements().stream().flatMap(r -> r.alternatives().stream())
                .map(a -> byId.get(a.eventId())).toList();
    }

    /** Niezmienniki każdego planu: bez duplikatów w planie i w planie B, szacunek wizyty w godzinach otwarcia oznaczony. */
    private static void checkCommon(PlanResponse plan) {
        List<EventDto> scheduled = events(plan.items());
        for (int i = 0; i < scheduled.size(); i++) {
            for (int j = i + 1; j < scheduled.size(); j++) {
                assertThat(SameEvent.similarTitles(SameEvent.titleWords(scheduled.get(i).title()),
                        SameEvent.titleWords(scheduled.get(j).title())))
                        .as(scheduled.get(i).id() + " ~ " + scheduled.get(j).id()).isFalse();
            }
        }
        for (PlanResponse.Replacement replacement : plan.planB().replacements()) {
            for (PlanResponse.Alternative alternative : replacement.alternatives()) {
                EventDto alt = byId.get(alternative.eventId());
                assertThat(scheduled).as(alt.id()).noneSatisfy(e -> {
                    assertThat(e.id()).isEqualTo(alt.id());
                });
                assertThat(scheduled).as("seria/tytuł " + alt.id()).allSatisfy(e -> {
                    assertThat(alt.seriesId() != null && alt.seriesId().equals(e.seriesId())).isFalse();
                    assertThat(SameEvent.similarTitles(SameEvent.titleWords(alt.title()), SameEvent.titleWords(e.title()))).isFalse();
                });
            }
        }
        Stream.concat(items(plan.items()).stream(),
                        plan.planB().rainVariant() == null ? Stream.empty() : items(plan.planB().rainVariant().items()).stream())
                .filter(e -> e.openingHours() != null)
                .forEach(e -> {
                    assertThat(e.flexible()).isTrue();
                    assertThat(e.warnings()).anyMatch(w -> w.startsWith("godziny otwarcia wg źródła") && w.endsWith("(szacunek)"));
                    assertThat(e.start()).isAfterOrEqualTo(e.eventStart());
                    assertThat(e.end()).isBeforeOrEqualTo(e.eventEnd());
                });
    }

    @Test
    void krystynaWednesdayGetsSeniorEventsAndNothingForOtherGroups() {
        PlanResponse plan = plan(krystyna("2026-12-02T10:00:00+01:00", "2026-12-02T18:00:00+01:00"), false);
        checkCommon(plan);
        List<EventDto> scheduled = events(plan.items());
        assertThat(scheduled).as("wydarzenie z grupą seniorzy").anySatisfy(e ->
                assertThat(e.audience().groups()).contains("seniorzy"));
        assertThat(items(plan.items())).allSatisfy(e -> assertThat(e.warnings()).noneMatch(w -> w.contains("seniorów")));
        assertThat(scheduled).noneMatch(e -> EventScorer.childrenOnly(e) || EventScorer.deafOnly(e));
    }

    @Test
    void krystynaSundayHasNoSignLanguageTourAndNoNightOrAdultOnlyParty() {
        PlanResponse plan = plan(krystyna("2026-12-06T12:00:00+01:00", "2026-12-06T18:00:00+01:00"), false);
        checkCommon(plan);
        assertThat(events(plan.items())).isNotEmpty().noneMatch(EventScorer::deafOnly);
        assertThat(items(plan.items())).allSatisfy(e -> assertThat(e.warnings()).noneMatch(w -> w.contains("seniorów")));
    }

    @Test
    void kubaWeekendIsFreeAndWithoutChildrenEvents() {
        for (String day : List.of("2026-12-05", "2026-12-06")) {
            PlanResponse plan = plan(kuba(day + "T12:00:00+01:00", OffsetDateTime.parse(day + "T00:00:00+01:00").plusDays(1).toString()),
                    day.endsWith("05"));
            checkCommon(plan);
            assertThat(events(plan.items())).as(day).isNotEmpty()
                    .allSatisfy(e -> assertThat(e.price().isFree()).as(e.id()).isTrue())
                    .noneMatch(EventScorer::childrenOnly);
            assertThat(alternatives(plan)).as(day + " plan B").noneMatch(EventScorer::childrenOnly);
        }
    }

    @Test
    void nowakowieRainySaturdayUseIndoorExhibitionWithOpeningHoursAndNoAdultOnlyEvents() {
        PlanResponse plan = plan(nowakowie("2026-12-05T10:00:00+01:00", "2026-12-05T19:00:00+01:00"), true);
        checkCommon(plan);
        List<EventItem> rainy = plan.planB().rainVariant() == null ? items(plan.items()) : items(plan.planB().rainVariant().items());
        assertThat(rainy).as("wystawa pod dachem w godzinach otwarcia w wariancie na deszcz")
                .anySatisfy(e -> {
                    assertThat(e.openingHours()).isNotNull();
                    assertThat(e.indoor()).isTrue();
                });
        assertThat(events(plan.items())).noneMatch(EventScorer::adultsOnly);
        assertThat(rainy.stream().map(e -> byId.get(e.eventId()))).noneMatch(EventScorer::adultsOnly);
    }

    @Test
    void olenaThursdayGetsLetsTalkInEnglish() {
        PlanResponse plan = plan(olena("2026-12-03T15:00:00+01:00", "2026-12-03T21:00:00+01:00"), false);
        checkCommon(plan);
        assertThat(events(plan.items())).anySatisfy(e -> {
            assertThat(e.languages()).containsAnyOf("en", "uk");
            assertThat(e.title()).startsWith("Let");
        });
    }

    @Test
    void olenaWeekendHasNoChildrenOrSignLanguageEvents() {
        for (String day : List.of("2026-12-05", "2026-12-06")) {
            PlanResponse plan = plan(olena(day + "T11:00:00+01:00", day + "T20:00:00+01:00"), day.endsWith("05"));
            checkCommon(plan);
            assertThat(events(plan.items())).as(day).isNotEmpty()
                    .noneMatch(e -> EventScorer.childrenOnly(e) || EventScorer.deafOnly(e));
        }
    }
}
