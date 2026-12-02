package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.agent.AgentDtos.AgentEvent;
import pl.smartapp.backend.agent.AgentDtos.SearchResponse;
import pl.smartapp.backend.agent.AgentPlanDtos.Item;
import pl.smartapp.backend.agent.AgentPlanDtos.PlanResponse;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.planner.InMemoryEvents;
import pl.smartapp.backend.planner.PlanService;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * replyLang: nasze teksty po angielsku i ukraińsku, dane (tytuły, miejsca) w oryginale, PL bez zmian.
 * "Teraz" = wtorek 2026-12-01 12:00 w Warszawie (jak w pozostałych testach agenta).
 */
class AgentReplyLangTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock NOON = Clock.fixed(Instant.parse("2026-12-01T11:00:00Z"), ZoneId.of("UTC"));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    /** Polskie słowa z naszych szablonów, które nie mogą przeciec do odpowiedzi EN/UK. */
    private static final List<String> POLISH_TEMPLATE_WORDS = List.of(
            "brak danych", "bezpłatne", "szacunek", "komunikacją", "pieszo", "Najpierw", "na koniec", "Przerwa",
            "Czasy dojazdu", "Prognoz", "pod dachem wg", "zamienniki", "Czytaj", "punkt");

    private final AgentEventFormatter en = new AgentEventFormatter(WARSAW, TODAY, ReplyLang.EN);
    private final AgentEventFormatter uk = new AgentEventFormatter(WARSAW, TODAY, ReplyLang.UK);

    // ================================================================ formatter

    @Test
    void whenInEnglishAndUkrainian() {
        EventDto event = TestEvents.event("e1", "2026-12-03T15:30:00+01:00", "2026-12-03T17:00:00+01:00", true);
        assertThat(en.when(event)).isEqualTo("Thursday, December 3, 15:30–17:00");
        assertThat(uk.when(event)).isEqualTo("четвер, 3 грудня, 15:30–17:00");
        assertThat(uk.date(LocalDate.of(2027, 1, 15))).isEqualTo("15 січня 2027 року");
        assertThat(en.date(LocalDate.of(2027, 1, 15))).isEqualTo("January 15, 2027");
    }

    @Test
    void unknownTimeKeepsSourceTextInOriginal() {
        EventDto event = TestEvents.withRaw(
                TestEvents.event("e1", "2026-03-04T00:00:00+01:00", "2026-12-16T23:59:00+01:00", false),
                new RawDto("04 marzec - 16 grudzień", "18:00-20:00"));

        assertThat(uk.when(event)).isEqualTo("у період з 4 березня по 16 грудня (джерело не вказує, у які дні), "
                + "година: немає даних (джерело вказує: 18:00-20:00)");
        assertThat(en.when(event)).startsWith("between March 4 and December 16").contains("time: no data");
    }

    @Test
    void pricesNeverTurnUnknownIntoFree() {
        assertThat(uk.price(new PriceDto(BigDecimal.ZERO, BigDecimal.ZERO, "PLN", true, null))).isEqualTo("безкоштовно");
        assertThat(uk.price(new PriceDto(null, null, "PLN", null, null))).isEqualTo("немає даних про ціну");
        assertThat(uk.price(new PriceDto(new BigDecimal("30"), new BigDecimal("45"), "PLN", false, null))).isEqualTo("30–45 злотих");
        assertThat(uk.price(new PriceDto(new BigDecimal("2"), null, "PLN", false, null))).isEqualTo("2 злоті");
        assertThat(uk.price(new PriceDto(new BigDecimal("12.5"), null, "PLN", false, null))).isEqualTo("12,50 злотого");
        assertThat(en.price(new PriceDto(new BigDecimal("12.5"), null, "PLN", false, null))).isEqualTo("12.50 zloty");
        assertThat(en.price(new PriceDto(null, null, "PLN", false, "bilety"))).isEqualTo("paid, no price data");
        assertThat(en.priceText("do 45 zł")).isEqualTo("up to 45 zloty");
        assertThat(uk.priceText("bezpłatne")).isEqualTo("безкоштовно");
        assertThat(uk.priceText("12,50 zł")).isEqualTo("12,50 злотого");
    }

    @Test
    void accessibilityAndOtherLabels() {
        AccessibilityDto a = new AccessibilityDto(false, true, null, null, null, null, null);
        assertThat(en.accessibility(a)).isEqualTo("wheelchair access: no; lift: yes; no data: accessible toilet, induction loop, "
                + "step-free access, Polish Sign Language interpreting");
        assertThat(uk.accessibility(null)).isEqualTo("немає даних про доступність");
        assertThat(uk.indoor(true)).isEqualTo("у приміщенні");
        assertThat(en.registration(false)).isEqualTo("no registration needed");
        assertThat(uk.languages(List.of("pl", "uk"))).isEqualTo("польська, українська");
        assertThat(en.category("wystawa")).isEqualTo("exhibition");
    }

    @Test
    void weatherSentenceIsTranslatedPhraseByPhrase() {
        String pl = "Prognoza Open-Meteo na 12:00–20:00: szansa opadów do 60%, opad do 0,5 mm/h, temperatura 3–5°C.";
        assertThat(AgentPlanService.weatherSummary(pl, en)).isEqualTo(
                "Open-Meteo forecast for 12:00–20:00: chance of precipitation up to 60%, precipitation up to 0.5 mm per hour, "
                        + "temperature 3–5°C.");
        assertThat(AgentPlanService.weatherSummary(pl, uk)).isEqualTo(
                "Прогноз Open-Meteo на 12:00–20:00: ймовірність опадів до 60%, опади до 0,5 мм за годину, температура 3–5°C.");
        assertThat(AgentPlanService.weatherSummary(pl, new AgentEventFormatter(WARSAW, TODAY))).isEqualTo(pl);
    }

    // ================================================================ search_events / get_event_details

    @Test
    void searchInUkrainianTranslatesOurTextsButNotTitles() {
        EventDto event = TestEvents.event("e1", "2026-12-01T18:00:00+01:00", null, true);
        SearchResponse response = searchService(List.of(event)).search(searchParams(null, "uk"));

        AgentEvent found = response.events().getFirst();
        assertThat(found.title()).isEqualTo("Wydarzenie e1"); // tytuł w oryginale
        assertThat(found.place()).isEqualTo("Miejsce e1");
        assertThat(found.when()).isEqualTo("вівторок, 1 грудня, 18:00");
        assertThat(found.price()).isEqualTo("безкоштовно");
        assertThat(found.category()).isEqualTo("зустріч");
        assertThat(found.indoor()).isEqualTo("немає даних");
        assertThat(response.query().day()).isEqualTo("вівторок, 1 грудня");
        assertThat(response.note()).startsWith("Називай лише те, що є в полях");
    }

    @Test
    void emptySearchAndUnknownDistrictInEnglish() {
        SearchResponse empty = searchService(List.of()).search(searchParams("Orunia", "en"));
        assertThat(empty.note()).startsWith("No results within 5 km of: Orunia-Św. Wojciech-Lipce. Try: a larger radius (radiusKm=10)");

        SearchResponse unknown = searchService(List.of()).search(searchParams("Zaspie", "english"));
        assertThat(unknown.note()).startsWith("I don't know the district “Zaspie”. Ask whether they mean: Zaspa");
    }

    @Test
    void invalidParameterSentenceIsInTheReplyLanguage() {
        AgentSearchParams bad = new AgentSearchParams(null, "20", "18", null, null, null, null, null, null, null,
                null, null, null, null, "uk");
        assertThatThrownBy(() -> searchService(List.of()).search(bad))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    assertThat(((ApiException) e).getBody().getDetail()).isEqualTo("fromHour має бути раніше за toHour (напр. fromHour=12, toHour=20).");
                    assertThat(((ApiException) e).getBody().getProperties()).containsEntry("code", "INVALID_PARAMETER");
                });
    }

    @Test
    void detailsInEnglish() {
        EventDto event = TestEvents.event("e1", "2026-12-01T18:00:00+01:00", null, true);
        EventQueryService events = mock(EventQueryService.class);
        when(events.getById("e1")).thenReturn(event);
        AgentEventService service = new AgentEventService(events, parser());

        AgentDtos.EventDetails details = service.details("e1", ReplyLang.EN);

        assertThat(details.when()).isEqualTo("Tuesday, December 1, 18:00");
        assertThat(details.languages()).isEqualTo("no data");
        assertThat(details.note()).startsWith("Say only what is in the fields");
        assertThat(service.details("e1").note()).startsWith("Podawaj tylko to, co jest w polach");
    }

    // ================================================================ make_plan

    @Test
    void planForOlenaInUkrainian() {
        PlanResponse response = planService().plan(planParams("""
                {"district":"Wrzeszcz","date":"today","fromHour":"17:30","toHour":"24","budget":"0","interests":"muzyka",
                 "replyLang":"uk"}"""));

        assertThat(response.spoken())
                .startsWith("План на вівторок, 1 грудня, старт: Wrzeszcz – 1 пункт.")
                .contains("О 20:00 «Jam session – otwarta scena» (Klub studencki we Wrzeszczu, безкоштовно).")
                .contains("Час дороги орієнтовний");
        Item event = response.items().stream().filter(i -> i.type().equals("event")).findFirst().orElseThrow();
        assertThat(event.title()).isEqualTo("Jam session – otwarta scena");
        assertThat(event.price()).isEqualTo("безкоштовно");
        assertThat(event.travel()).matches("приблизно \\d+ хвилин[аи]? (пішки|громадським транспортом) \\(орієнтовно\\)");
        assertThat(response.nextParams().replyLang()).isEqualTo("uk");
        assertThat(response.weather()).startsWith("Прогнозу погоди на цей термін не маю");
        assertThat(response.note()).startsWith("Читай spoken");
        assertThat(response.adjustments()).isNotEmpty().allSatisfy(a -> assertThat(a).matches(".*\\p{IsCyrillic}.*"));
        assertNoPolishTemplates(response);
    }

    @Test
    void englishPlanWithBreaksNotesAndPlanB() {
        PlanResponse response = planService().plan(planParams("""
                {"district":"Orunia","fromHour":14,"toHour":22,"needs":["laska"],"replyLang":"en"}"""));

        assertThat(response.spoken()).startsWith("Plan for Tuesday, December 1, starting from Orunia-Św. Wojciech-Lipce – 2 stops. First at 15:00 “");
        assertThat(response.nextParams().replyLang()).isEqualTo("en");
        assertNoPolishTemplates(response);
    }

    @Test
    void nextParamsKeepTheLanguageAndUkrainianCommandsWork() {
        AgentPlanService service = planService();
        PlanResponse first = service.plan(planParams("{\"district\":\"Wrzeszcz\",\"fromHour\":\"12\",\"replyLang\":\"ua\"}"));
        assertThat(first.nextParams().replyLang()).isEqualTo("uk");

        // Agent odsyła nextParams + command "без вечора" (z listy adjustments) - planner dostaje "bez wieczoru".
        PlanResponse changed = service.plan(planParams("""
                {"district":"Wrzeszcz","fromHour":"12","replyLang":"uk","command":"без вечора"}"""));
        assertThat(changed.nextParams().toHour()).isEqualTo("18:00");
        assertThat(changed.nextParams().replyLang()).isEqualTo("uk");
        assertThat(changed.spoken()).startsWith("План на");
    }

    @Test
    void polishStaysPolishAndUnknownLanguageFallsBackToPolish() {
        PlanResponse response = planService().plan(planParams("""
                {"district":"Wrzeszcz","date":"today","fromHour":"17:30","toHour":"24","budget":"0","interests":"muzyka",
                 "replyLang":"klingon"}"""));
        assertThat(response.spoken()).startsWith("Plan na wtorek 1 grudnia, start: Wrzeszcz – 1 punkt.");
        assertThat(response.nextParams().replyLang()).isEqualTo("pl");
        assertThat(response.adjustments()).containsExactly("później");
    }

    @Test
    void unknownDistrictAndErrorsInUkrainian() {
        PlanResponse response = planService().plan(planParams("{\"district\":\"Zaspie\",\"replyLang\":\"uk\"}"));
        assertThat(response.spoken()).startsWith("Я не знаю району «Zaspie». Запитай, чи йдеться про: Zaspa");

        assertThatThrownBy(() -> planService().plan(planParams("{\"budget\":\"dużo\",\"replyLang\":\"en\"}")))
                .satisfies(e -> assertThat(((ApiException) e).getBody().getDetail())
                        .isEqualTo("budget must be an amount in zloty, e.g. 50 (got 'dużo')."));
    }

    @Test
    void emptyPlanExplainsInEnglishFromStats() {
        PlanResponse response = planService().plan(planParams("""
                {"date":"2026-12-20","replyLang":"en"}"""));
        assertThat(response.items()).isEmpty();
        assertThat(response.spoken()).startsWith("I couldn't make a plan");
        assertNoPolishTemplates(response);
    }

    // ---------------------------------------------------------------- pomocnicze

    private static void assertNoPolishTemplates(PlanResponse response) {
        StringBuilder ours = new StringBuilder(response.spoken()).append(' ').append(response.weather()).append(' ')
                .append(response.note()).append(' ').append(response.planB());
        for (Item item : response.items()) {
            ours.append(' ').append(item.time()).append(' ').append(item.price()).append(' ').append(item.travel())
                    .append(' ').append(item.notes());
            if (item.type().equals("break")) {
                ours.append(' ').append(item.title());
            }
        }
        String text = ours.toString();
        for (Item item : response.items()) { // tytuły i miejsca ze źródeł mogą być po polsku - wycinamy je
            if (item.title() != null && item.type().equals("event")) {
                text = text.replace(item.title(), "").replace(item.place(), "");
            }
        }
        for (String word : POLISH_TEMPLATE_WORDS) {
            assertThat(text).as("polski szablon '%s' w: %s", word, text).doesNotContain(word);
        }
    }

    private static AgentQueryParser parser() {
        return new AgentQueryParser(NOON, WARSAW, new DistrictResolver(new DistrictCatalog()));
    }

    private static AgentEventService searchService(List<EventDto> data) {
        EventQueryService events = mock(EventQueryService.class);
        when(events.search(any())).thenReturn(data.stream().map(e -> new EventSearchResultDto(e, null, false)).toList());
        return new AgentEventService(events, parser());
    }

    private static AgentSearchParams searchParams(String district, String replyLang) {
        return new AgentSearchParams(null, null, null, district, null, null, null, null, null, null,
                null, null, null, null, replyLang);
    }

    private static AgentPlanService planService() {
        DistrictResolver districts = new DistrictResolver(new DistrictCatalog());
        PlanService plans = new PlanService(InMemoryEvents.of(InMemoryEvents.load("../data/mock_events.json")),
                districts, (from, to) -> Optional.empty(), NOON, WARSAW);
        return new AgentPlanService(plans, parser(), districts, NOON);
    }

    private static AgentPlanParams planParams(String json) {
        return JSON.readValue(json, AgentPlanParams.class);
    }
}
