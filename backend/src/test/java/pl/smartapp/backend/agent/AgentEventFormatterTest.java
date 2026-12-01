package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sedno narzędzi agenta: formatowanie nie może niczego dopisać.
 * timeKnown=false nigdy nie daje "00:00", cena null nigdy nie daje "0 zł", dostępność null = "brak danych".
 */
class AgentEventFormatterTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private final AgentEventFormatter formatter = new AgentEventFormatter(WARSAW, LocalDate.of(2026, 12, 1));

    // ---------------------------------------------------------------- kiedy

    @Test
    void knownTimeWithEndOnSameDay() {
        EventDto event = TestEvents.event("e1", "2026-12-03T15:30:00+01:00", "2026-12-03T17:00:00+01:00", true);
        assertThat(formatter.when(event)).isEqualTo("czwartek 3 grudnia, 15:30–17:00");
    }

    @Test
    void knownTimeWithoutEnd() {
        EventDto event = TestEvents.event("e1", "2026-12-02T18:00:00+01:00", null, true);
        assertThat(formatter.when(event)).isEqualTo("środa 2 grudnia, 18:00");
    }

    @Test
    void convertsUtcToWarsawTime() {
        EventDto event = TestEvents.event("e1", "2026-12-05T09:00:00Z", null, true);
        assertThat(formatter.when(event)).isEqualTo("sobota 5 grudnia, 10:00");
    }

    @Test
    void unknownTimeNeverSaysMidnight() {
        EventDto event = TestEvents.event("e1", "2026-12-04T00:00:00+01:00", null, false);

        String when = formatter.when(event);

        assertThat(when).isEqualTo("piątek 4 grudnia, godzina: brak danych");
        assertThat(when).doesNotContain("00:00");
    }

    @Test
    void unknownTimeQuotesSourceTextWhenAvailable() {
        EventDto event = TestEvents.withRaw(
                TestEvents.event("e1", "2026-03-04T00:00:00+01:00", "2026-12-16T23:59:00+01:00", false),
                new RawDto("04 marzec - 16 grudzień", "18:00-20:00"));

        String when = formatter.when(event);

        assertThat(when).isEqualTo("w okresie od 4 marca do 16 grudnia (źródło nie podaje, w które dni), godzina: brak danych (źródło podaje: 18:00-20:00)");
        assertThat(when).doesNotContain("00:00").doesNotContain("23:59");
    }

    @Test
    void polishWeekdaysAndMonthsInGenitive() {
        assertThat(formatter.dayAndDate(LocalDate.of(2026, 12, 7))).isEqualTo("poniedziałek 7 grudnia");
        assertThat(formatter.dayAndDate(LocalDate.of(2026, 12, 6))).isEqualTo("niedziela 6 grudnia");
        assertThat(formatter.dayAndDate(LocalDate.of(2026, 5, 1))).isEqualTo("piątek 1 maja");
        assertThat(formatter.date(LocalDate.of(2027, 1, 15))).isEqualTo("15 stycznia 2027"); // inny rok -> z rokiem
    }

    // ---------------------------------------------------------------- cena

    @Test
    void freePrice() {
        assertThat(AgentEventFormatter.price(new PriceDto(BigDecimal.ZERO, BigDecimal.ZERO, "PLN", true, "wstęp wolny")))
                .isEqualTo("bezpłatne");
    }

    @Test
    void singleAndRangePrices() {
        assertThat(AgentEventFormatter.price(new PriceDto(new BigDecimal("30.00"), new BigDecimal("30.00"), "PLN", false, null)))
                .isEqualTo("30 zł");
        assertThat(AgentEventFormatter.price(new PriceDto(new BigDecimal("30"), new BigDecimal("45"), "PLN", false, null)))
                .isEqualTo("30–45 zł");
        assertThat(AgentEventFormatter.price(new PriceDto(new BigDecimal("12.5"), null, "PLN", null, null)))
                .isEqualTo("12,50 zł");
    }

    @Test
    void unknownPriceIsNeverZero() {
        String price = AgentEventFormatter.price(new PriceDto(null, null, "PLN", null, null));
        assertThat(price).isEqualTo("brak danych o cenie");
        assertThat(price).doesNotContain("0 zł");

        assertThat(AgentEventFormatter.price(new PriceDto(null, null, "PLN", false, "bilety")))
                .isEqualTo("płatne, brak danych o cenie");
        assertThat(AgentEventFormatter.price(new PriceDto(null, new BigDecimal("45"), "PLN", null, null)))
                .isEqualTo("do 45 zł");
        assertThat(AgentEventFormatter.price(null)).isEqualTo("brak danych o cenie");
    }

    // ---------------------------------------------------------------- dostępność

    @Test
    void accessibilityListsOnlyKnownValuesAndGroupsTheRest() {
        AccessibilityDto a = new AccessibilityDto(false, true, null, null, null, null, null);

        assertThat(AgentEventFormatter.accessibility(a)).isEqualTo(
                "dostęp dla wózków: nie; winda: tak; brak danych: toaleta dostępna, pętla indukcyjna, bez schodów, tłumaczenie PJM");
    }

    @Test
    void accessibilityAllNullOrMissing() {
        assertThat(AgentEventFormatter.accessibility(new AccessibilityDto(null, null, null, null, null, null, "tekst")))
                .isEqualTo("brak danych o dostępności");
        assertThat(AgentEventFormatter.accessibility(null)).isEqualTo("brak danych o dostępności");
    }

    // ---------------------------------------------------------------- pozostałe

    @Test
    void placeUsesAddressOrDistrict() {
        assertThat(AgentEventFormatter.place(new EventDto.VenueDto("Stacja Orunia", "Dworcowa 9", "Orunia", null, null)))
                .isEqualTo("Stacja Orunia, Dworcowa 9");
        assertThat(AgentEventFormatter.place(new EventDto.VenueDto("Klub Zaspa", null, "Zaspa", null, null)))
                .isEqualTo("Klub Zaspa");
        assertThat(AgentEventFormatter.place(new EventDto.VenueDto("Klub", null, "Zaspa", null, null)))
                .isEqualTo("Klub (Zaspa)");
    }

    @Test
    void unknownFlagsSayNoData() {
        assertThat(AgentEventFormatter.indoor(null)).isEqualTo("brak danych");
        assertThat(AgentEventFormatter.indoor(true)).isEqualTo("pod dachem");
        assertThat(AgentEventFormatter.registration(null)).isEqualTo("brak danych");
        assertThat(AgentEventFormatter.languages(java.util.List.of())).isEqualTo("brak danych");
        assertThat(AgentEventFormatter.languages(java.util.List.of("pl", "uk"))).isEqualTo("polski, ukraiński");
    }

    @Test
    void descriptionIsCutAfterLastFullSentence() {
        String sentence = "To jest zdanie testowe o wydarzeniu w Gdańsku. "; // 48 znaków
        String text = sentence.repeat(12); // ~576 znaków

        String result = AgentEventFormatter.shortDescription(text);

        assertThat(result).hasSizeLessThanOrEqualTo(400).endsWith("Gdańsku.");
        assertThat(AgentEventFormatter.shortDescription("Krótki\nopis.")).isEqualTo("Krótki opis.");
        assertThat(AgentEventFormatter.shortDescription(null)).isNull();
    }

    @Test
    void descriptionWithoutSentenceEndIsCutOnWord() {
        String text = "słowo ".repeat(100);
        assertThat(AgentEventFormatter.shortDescription(text)).endsWith("słowo…").hasSizeLessThanOrEqualTo(401);
    }

    @Test
    void parsesOffsetsConsistently() {
        // sanity: dane GAK mają offset +01:00 - nie przesuwamy dnia
        EventDto event = TestEvents.event("e1", OffsetDateTime.parse("2026-12-01T23:30:00+01:00").toString(), null, true);
        assertThat(formatter.when(event)).isEqualTo("wtorek 1 grudnia, 23:30");
    }
}
