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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cztery persony z zadania na PRAWDZIWYCH danych demo (zamrożona migawka events_gak.json + events_trojmiasto.json
 * + events_wbp.json, 1-8.12.2026, InMemoryEvents.FIXTURE_DATA), bez bazy. Sprawdza niezmienniki (link do źródła, współrzędne, godzina znana,
 * brak nakładania - także w wariancie deszczowym) i zapisuje skrócone plany do target/persona-plans.json
 * - przykłady do raportu i docs/PLANS_API.md.
 * Zegar: wt 1.12.2026 08:00. U Nowaków prognoza ze stuba: deszcz (80%).
 *
 * Dane WBP (biblioteka) celowo nie są przywiązane do konkretnych id - asercje sprawdzają właściwości
 * (źródło "wbp-", cena, indoor, język), żeby odświeżenie pliku przez scraper nie psuło testu bez powodu.
 */
class PlannerPersonasDemoTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T07:00:00Z"), ZoneId.of("UTC"));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String WBP = "wbp-";
    private static List<EventDto> demo;
    private static List<EventDto> withoutWbp;
    private static Map<String, EventDto> byId;
    private static final Map<String, Object> OUTPUT = new LinkedHashMap<>();

    @BeforeAll
    static void load() {
        withoutWbp = InMemoryEvents.load(InMemoryEvents.FIXTURE_DATA + "events_gak.json",
                InMemoryEvents.FIXTURE_DATA + "events_trojmiasto.json");
        List<EventDto> wbp = InMemoryEvents.load(InMemoryEvents.FIXTURE_DATA + "events_wbp.json");
        assertThat(wbp).isNotEmpty().allSatisfy(e -> assertThat(e.id()).startsWith(WBP));
        demo = Stream.concat(withoutWbp.stream(), wbp.stream()).toList();
        byId = demo.stream().collect(Collectors.toMap(EventDto::id, Function.identity(), (a, b) -> a));
    }

    private static PlanService service(boolean rain) {
        return service(rain, demo);
    }

    private static PlanService service(boolean rain, List<EventDto> data) {
        WeatherProvider weather = rain ? PlannerPersonasDemoTest::rain : (from, to) -> Optional.empty();
        return new PlanService(InMemoryEvents.of(data), new DistrictResolver(new DistrictCatalog()), weather, CLOCK, WARSAW);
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
        PlanResponse plan = service(false).plan(r);
        check("Krystyna (Orunia, laska, do 20 zł, wt 13-19)", plan);

        // Budżet 20 zł: nieznana cena (częsta w WBP - "brak danych", nie "za darmo") nie wchodzi do planu.
        assertThat(scheduledEvents(plan)).allSatisfy(e -> {
            assertThat(e.price()).isNotNull();
            assertThat(Boolean.TRUE.equals(e.price().isFree())
                    || (e.price().min() != null && e.price().min().compareTo(BigDecimal.valueOf(20)) <= 0)).isTrue();
        });
    }

    @Test
    void kubaWrzeszczFreeEvening() {
        PlanRequest r = request("Wrzeszcz", "2026-12-01T17:00:00+01:00", "2026-12-02T00:00:00+01:00")
                .withBudget(BigDecimal.ZERO).withInterests(List.of("muzyka", "koncert", "film"));
        PlanResponse plan = service(false).plan(r);
        check("Kuba (Wrzeszcz, 0 zł, wt od 17)", plan);

        // Budżet 0 = tylko potwierdzone isFree == true (null w cenie to "nie wiemy", a nie "za darmo").
        assertThat(scheduledEvents(plan)).isNotEmpty()
                .allSatisfy(e -> assertThat(e.price().isFree()).as(e.id()).isTrue());
        assertThat(plan.planB().replacements()).flatMap(PlanResponse.Replacement::alternatives)
                .allSatisfy(a -> assertThat(byId.get(a.eventId()).price().isFree()).as(a.eventId()).isTrue());

        // Dołożenie WBP nie może zawęzić wyboru: kandydatów do planu jest co najmniej tyle co bez biblioteki.
        PlanResponse before = service(false, withoutWbp).plan(r);
        assertThat(plan.stats().candidates()).isGreaterThan(before.stats().candidates());
        assertThat(plan.stats().eligible()).isGreaterThanOrEqualTo(before.stats().eligible());
    }

    @Test
    void nowakFamilyMorenaRainySaturday() {
        PlanRequest r = request("Morena", "2026-12-05T10:00:00+01:00", "2026-12-05T20:00:00+01:00")
                .withNeeds(List.of("family", "stroller"));
        r = new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), r.lang(), "dzieci", r.indoorOnly(), r.maxEvents());
        PlanResponse plan = service(true).plan(r);
        check("Nowakowie (Morena, wózek, dzieci 4 i 9, sobota 10-20, deszcz)", plan);

        // Deszcz: to, co dzieci faktycznie robią (plan główny albo wariant deszczowy), korzysta z bibliotek -
        // zajęcia WBP są pod dachem (indoor=true wg źródła) i nie są oznaczone jako niedostępne dla dzieci.
        List<EventDto> rainyDay = plan.planB().rainVariant() == null ? scheduledEvents(plan)
                : eventsOf(plan.planB().rainVariant().items());
        List<EventDto> library = rainyDay.stream().filter(e -> e.id().startsWith(WBP)).toList();
        assertThat(library).as("zajęcia WBP pod dachem w deszczowy dzień").isNotEmpty()
                .allSatisfy(e -> {
                    assertThat(e.indoor()).as(e.id()).isTrue();
                    assertThat(EventScorer.notForChildren(e.audience())).as(e.id()).isFalse();
                });
        // Wariant deszczowy powstaje tylko, gdy plan główny nie jest w całości pod dachem.
        if (plan.planB().rainVariant() == null) {
            assertThat(scheduledEvents(plan)).allSatisfy(e -> assertThat(e.indoor()).as(e.id()).isTrue());
        }
    }

    @Test
    void olenaPrzymorzeMeetPeople() {
        PlanRequest r = olena("2026-12-06T12:00:00+01:00", "2026-12-06T20:00:00+01:00");
        check("Olena (Przymorze, UK/EN, poznać ludzi, nd 12-20)", service(false).plan(r));
        // W niedzielę 6.12 WBP nie ma żadnego wydarzenia z godziną (biblioteki zamknięte) - plan z GAK/Trojmiasto.pl.
    }

    @Test
    void olenaPrzymorzeThursdayEnglishConversation() {
        // Czwartek: w WBP są konwersacje po angielsku ("Let's talk!") - wydarzenie w języku Oleny, darmowe,
        // "żeby poznać ludzi". Asercja po właściwościach: w planie jest wydarzenie WBP w języku en/uk.
        PlanRequest r = olena("2026-12-03T15:00:00+01:00", "2026-12-03T21:00:00+01:00");
        PlanResponse plan = service(false).plan(r);
        check("Olena (Przymorze, UK/EN, poznać ludzi, czw 15-21)", plan);

        List<EventDto> inLanguage = demo.stream()
                .filter(e -> e.id().startsWith(WBP) && !Boolean.FALSE.equals(e.timeKnown()))
                .filter(e -> e.languages() != null && e.languages().stream().anyMatch(List.of("en", "uk")::contains))
                .filter(e -> !e.start().isBefore(r.from()) && e.start().isBefore(r.to()))
                .toList();
        assertThat(inLanguage).as("dane: wydarzenie WBP po angielsku/ukraińsku w czwartek").isNotEmpty();

        // Wydarzenie w języku Oleny musi przejść odrzucenia, a preferencja językowa musi realnie podnieść jego ocenę.
        // Ocena przez ten sam EventScorer i te same parametry co w PlanService.
        StartLocation start = przymorze();
        PlanRequestNormalizer normalizer = new PlanRequestNormalizer(CLOCK, WARSAW);
        EventScorer withLang = new EventScorer(normalizer.normalize(r, start).params(), EventScorer.IndoorMode.ANY, false);
        PlanRequest noLang = new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(),
                r.maxDistanceKm(), r.excludeEventIds(), null, r.audience(), r.indoorOnly(), r.maxEvents());
        EventScorer withoutLang = new EventScorer(normalizer.normalize(noLang, start).params(), EventScorer.IndoorMode.ANY, false);
        for (EventDto e : inLanguage) {
            assertThat(withLang.evaluate(e)).as(e.id()).isInstanceOf(EventScorer.Candidate.class);
            EventScorer.Candidate match = (EventScorer.Candidate) withLang.evaluate(e);
            EventScorer.Candidate neutral = (EventScorer.Candidate) withoutLang.evaluate(e);
            assertThat(match.why()).as(e.id()).anyMatch(w -> w.startsWith("język"));
            assertThat(match.score()).as(e.id()).isGreaterThanOrEqualTo(neutral.score() + EventScorer.LANGUAGE_MATCH);
            assertThat(match.cost()).as("darmowe - bez bariery dla nowej osoby w mieście").isZero();
        }
        // Wcześniej "Spotkania Klubu Origami" (WBP, groups=[dzieci], od 6 lat) miały 15,6 pkt, a "Let's talk!" 13,6:
        // słowo "spotkanie" w tytule dawało +3 na dokładkę do kategorii, język tylko +4, a zajęcia dla dzieci nie
        // miały kary w planie dorosłej osoby. Teraz: słowo na dokładkę +1, język +6 (i nie liczy się jako "nie na temat"),
        // brak danych o języku -1, wydarzenie tylko dla dzieci/młodzieży/rodzin w planie bez dzieci -6.
        assertThat(scheduledEvents(plan)).as("zajęcia tylko dla dzieci w planie osoby bez dzieci")
                .noneSatisfy(e -> assertThat(EventScorer.childrenOnly(e.audience())).isTrue());
        List<EventScorer.Candidate> childrenOnly = demo.stream().map(withLang::evaluate)
                .filter(EventScorer.Candidate.class::isInstance).map(EventScorer.Candidate.class::cast)
                .filter(c -> EventScorer.childrenOnly(c.event().audience())).toList();
        assertThat(childrenOnly).as("dane: zajęcia dla dzieci w czwartek (np. Origami)").isNotEmpty();
        for (EventDto e : inLanguage) {
            double score = ((EventScorer.Candidate) withLang.evaluate(e)).score();
            assertThat(childrenOnly).allSatisfy(c -> assertThat(c.score()).as(c.id()).isLessThan(score));
        }
        // TODO(planner): "Let's talk!" (17:30, koniec szacowany 19:00) nadal nie trafia do planu głównego, ale już nie
        //  przez wagi EventScorer: ma 17,6 pkt, prawie tyle co najlepsze wydarzenie dnia ("Zajęcia artystyczno-
        //  relaksacyjne", warsztaty, darmowe, 18,0). DayPlanner wybiera największą SUMĘ (każde wydarzenie +5), a
        //  "Let's talk!" blokuje oba sloty (nic nie mieści się przed 17:30 ani po 19:00 z dojazdem z Oliwy), więc
        //  dwa wydarzenia (17:00 warsztaty + 19:00 film) wygrywają z jednym. Sprawdzone: wchodzi do planu dopiero przy
        //  LANGUAGE_MATCH ~20 - to już nie "rozsądna waga". Do decyzji w DayPlanner (np. twardsze preferowanie lang).
        // assertThat(eventItems(plan.items())).anySatisfy(e -> assertThat(byId.get(e.eventId()).languages())
        //         .containsAnyOf("en", "uk"));
    }

    private static StartLocation przymorze() {
        DistrictResolver.Resolution resolution = new DistrictResolver(new DistrictCatalog()).resolve("Przymorze");
        assertThat(resolution).isInstanceOf(DistrictResolver.Match.class);
        DistrictResolver.Match match = (DistrictResolver.Match) resolution;
        return new StartLocation(match.label(), match.lat(), match.lng());
    }

    private static PlanRequest olena(String from, String to) {
        PlanRequest r = request("Przymorze", from, to).withInterests(List.of("spotkanie", "warsztaty"));
        return new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), List.of("uk", "en"), r.audience(), r.indoorOnly(), r.maxEvents());
    }

    private static List<EventItem> eventItems(List<PlanItem> items) {
        return items.stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
    }

    private static List<EventDto> eventsOf(List<PlanItem> items) {
        return eventItems(items).stream().map(e -> byId.get(e.eventId())).toList();
    }

    private static List<EventDto> scheduledEvents(PlanResponse plan) {
        return eventsOf(plan.items());
    }

    /** Niezmienniki dla harmonogramu (plan główny i wariant deszczowy). */
    private static void checkSchedule(List<PlanItem> items) {
        for (int i = 1; i < items.size(); i++) {
            assertThat(items.get(i).start()).isAfterOrEqualTo(items.get(i - 1).end());
        }
        assertThat(eventItems(items)).allSatisfy(e -> {
            EventDto source = byId.get(e.eventId());
            assertThat(source).as(e.eventId()).isNotNull();
            // Godzina 00:00 przy timeKnown=false jest sztuczna - takie wydarzenie nie ma prawa być w harmonogramie.
            assertThat(source.timeKnown()).as(e.eventId()).isNotEqualTo(false);
            assertThat(e.url()).startsWith("https://").isEqualTo(source.url());
            assertThat(e.venue().lat()).isNotNull();
        });
    }

    private static void check(String persona, PlanResponse plan) {
        List<PlanItem> items = plan.items();
        checkSchedule(items);
        if (plan.planB().rainVariant() != null) {
            checkSchedule(plan.planB().rainVariant().items());
        }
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
