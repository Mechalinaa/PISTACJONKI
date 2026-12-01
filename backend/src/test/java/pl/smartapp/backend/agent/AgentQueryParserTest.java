package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.agent.AgentQueryParser.AgentQuery;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.events.dto.EventFilter.AudienceType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Parsowanie parametrów od modelu językowego. "Teraz" = wtorek 2026-12-01 14:20 w Warszawie. */
class AgentQueryParserTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T13:20:00Z"), ZoneId.of("UTC"));
    private final AgentQueryParser parser =
            new AgentQueryParser(CLOCK, WARSAW, new DistrictResolver(new DistrictCatalog()));

    @Test
    void defaultsToTodayFromNowUntilEndOfDay() {
        AgentQuery q = parser.parse(AgentSearchParams.empty());

        assertThat(q.date()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(q.from().toLocalTime()).hasToString("14:20");
        assertThat(q.to()).isEqualTo(LocalDate.of(2026, 12, 2).atStartOfDay(WARSAW));
        assertThat(q.start()).isNull();
        assertThat(q.radiusKm()).isNull();
        assertThat(q.limit()).isEqualTo(5);
    }

    @Test
    void relativeDatesInEnglishAndPolish() {
        LocalDate today = LocalDate.of(2026, 12, 1); // wtorek
        assertThat(parser.parseDate("today", today)).isEqualTo(today);
        assertThat(parser.parseDate("dziś", today)).isEqualTo(today);
        assertThat(parser.parseDate("tomorrow", today)).isEqualTo(today.plusDays(1));
        assertThat(parser.parseDate("Jutro", today)).isEqualTo(today.plusDays(1));
        assertThat(parser.parseDate("2026-12-05", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parser.parseDate("sobota", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parser.parseDate("w sobotę", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parser.parseDate("wtorek", today)).isEqualTo(today); // dziś też jest wtorek
    }

    @Test
    void rejectsUnknownAndPastDates() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThatThrownBy(() -> parser.parseDate("kiedyś", today)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parseDate("2026-11-30", today)).isInstanceOf(ApiException.class);
    }

    @Test
    void hourWindowOnAnotherDay() {
        AgentQuery q = parser.parse(params("tomorrow", "12", "20:30", null));

        assertThat(q.from()).isEqualTo(LocalDate.of(2026, 12, 2).atTime(12, 0).atZone(WARSAW));
        assertThat(q.to()).isEqualTo(LocalDate.of(2026, 12, 2).atTime(20, 30).atZone(WARSAW));
    }

    @Test
    void todayWindowNeverStartsInThePast() {
        AgentQuery q = parser.parse(params("today", "12", "20", null));
        assertThat(q.from().toLocalTime()).hasToString("14:20");
    }

    @Test
    void rejectsInvertedOrInvalidHours() {
        assertThatThrownBy(() -> parser.parse(params("tomorrow", "20", "12", null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parse(params("tomorrow", "25", null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parse(params("tomorrow", "wieczorem", null, null))).isInstanceOf(ApiException.class);
    }

    @Test
    void districtBecomesStartPointWithDefaultRadius() {
        AgentQuery q = parser.parse(params("today", null, null, "zaspa"));

        assertThat(q.start().label()).isEqualTo("Zaspa");
        assertThat(q.radiusKm()).isEqualTo(5.0);
        assertThat(q.unknownDistrict()).isNull();
    }

    @Test
    void unknownDistrictIsNotAnErrorButCarriesSuggestions() {
        AgentQuery q = parser.parse(params("today", null, null, "Oruni"));

        assertThat(q.start()).isNull();
        assertThat(q.unknownDistrict()).isEqualTo("Oruni");
        assertThat(q.didYouMean()).isNotEmpty();
    }

    @Test
    void categoriesAcceptContractValuesAndSynonyms() {
        assertThat(AgentQueryParser.parseCategories("muzyka,sport"))
                .containsExactly(EventCategory.MUZYKA, EventCategory.SPORT);
        assertThat(AgentQueryParser.parseCategories("Koncert, ruch, kino"))
                .containsExactly(EventCategory.MUZYKA, EventCategory.SPORT, EventCategory.FILM);
        assertThat(AgentQueryParser.parseCategories("koncert,muzyka")).containsExactly(EventCategory.MUZYKA);
        assertThat(AgentQueryParser.parseCategories(null)).isEmpty();
        assertThatThrownBy(() -> AgentQueryParser.parseCategories("muzyka,disco polo"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("disco polo");
    }

    @Test
    void otherParameters() {
        assertThat(AgentQueryParser.parseAudience("senior")).isEqualTo(AudienceType.SENIOR);
        assertThat(AgentQueryParser.parseAudience("rodzina")).isEqualTo(AudienceType.FAMILY);
        assertThat(AgentQueryParser.parseBoolean("free", "true")).isTrue();
        assertThat(AgentQueryParser.parseBoolean("free", "tak")).isTrue();
        assertThat(AgentQueryParser.parseBoolean("free", null)).isNull();
        assertThat(AgentQueryParser.parseDecimal("maxPrice", "49,90")).isEqualByComparingTo(new BigDecimal("49.90"));
        assertThat(AgentQueryParser.parseLang("UK, en")).containsExactly("uk", "en");
        assertThat(AgentQueryParser.parseLimit("50")).isEqualTo(10);
        assertThat(AgentQueryParser.parseLimit("0")).isEqualTo(1);
        assertThatThrownBy(() -> AgentQueryParser.parseLang("ukrainian")).isInstanceOf(ApiException.class);
    }

    @Test
    void coordinatesMustComeTogether() {
        AgentSearchParams onlyLat = new AgentSearchParams(null, null, null, null, "54.39", null,
                null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> parser.parse(onlyLat)).isInstanceOf(ApiException.class);
    }

    private static AgentSearchParams params(String date, String fromHour, String toHour, String district) {
        return new AgentSearchParams(date, fromHour, toHour, district, null, null, null, null, null, null,
                null, null, null, null);
    }
}
