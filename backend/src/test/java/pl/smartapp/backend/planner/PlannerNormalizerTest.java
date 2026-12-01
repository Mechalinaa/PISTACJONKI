package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.planner.PlanRequestNormalizer.Normalized;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pl.smartapp.backend.planner.PlannerFixtures.START;
import static pl.smartapp.backend.planner.PlannerFixtures.WARSAW;
import static pl.smartapp.backend.planner.PlannerFixtures.at;
import static pl.smartapp.backend.planner.PlannerFixtures.normalizer;

/** Normalizacja żądania planu: wartości domyślne, walidacja, echo "request". Zegar: wt 1.12.2026 10:00. */
class PlannerNormalizerTest {

    @Test
    void defaultsFromNowRoundedUpToTenPm() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T09:07:30Z"), ZoneId.of("UTC")); // 10:07:30 w Warszawie
        Normalized n = new PlanRequestNormalizer(clock, WARSAW).normalize(PlanRequest.empty(), START);

        assertThat(n.request().from()).isEqualTo(at("10:15"));
        assertThat(n.request().to()).isEqualTo(at("22:00"));
        assertThat(n.request().maxDistanceKm()).isEqualTo(10.0);
        assertThat(n.request().maxEvents()).isEqualTo(4);
        assertThat(n.request().indoorOnly()).isFalse();
        assertThat(n.request().start()).isEqualTo(new StartPoint("Wrzeszcz", 54.38, 18.6));
    }

    @Test
    void onlyToOnAnotherDayStartsThatDayAtTen() {
        Normalized n = normalizer().normalize(PlanRequest.empty().withTo(at("2026-12-05T20:00:00+01:00")), null);

        assertThat(n.request().from()).isEqualTo(at("2026-12-05T10:00:00+01:00"));
        assertThat(n.request().maxDistanceKm()).isNull(); // bez startu - bez limitu odległości
    }

    @Test
    void fromAfterTenPmEndsAtMidnight() {
        Normalized n = normalizer().normalize(PlanRequest.empty().withFrom(at("22:30")), null);
        assertThat(n.request().to()).isEqualTo(at("2026-12-02T00:00:00+01:00"));
    }

    @Test
    void fromNotBeforeToIsRejected() {
        assertThatThrownBy(() -> normalizer().normalize(PlannerFixtures.window("18:00", "12:00"), null))
                .isInstanceOf(PlanValidationException.class)
                .hasMessageContaining("from musi być wcześniej niż to")
                .extracting(e -> ((PlanValidationException) e).code()).isEqualTo("INVALID_TIME_WINDOW");
    }

    @Test
    void windowLongerThanADayIsRejected() {
        assertThatThrownBy(() -> normalizer().normalize(
                PlannerFixtures.window("10:00", "2026-12-03T10:00:00+01:00"), null))
                .hasMessageContaining("24 godziny");
    }

    @Test
    void halfOfCoordinatesIsRejected() {
        assertThatThrownBy(() -> PlanRequestNormalizer.coordinates(new StartPoint(null, 54.3, null)))
                .isInstanceOf(PlanValidationException.class)
                .extracting(e -> ((PlanValidationException) e).code()).isEqualTo("INVALID_START");
        assertThat(PlanRequestNormalizer.coordinates(new StartPoint(null, 54.3, 18.6)).label()).isEqualTo("podany punkt");
    }

    @Test
    void needsAcceptCodesAndSimpleAliases() {
        Normalized n = normalizer().normalize(PlanRequest.empty()
                .withNeeds(List.of("wheelchair", "laska", "Wózek dziecięcy", "stepfree", "toaleta")), START);

        assertThat(n.request().needs()).containsExactly("wheelchair", "stepFree", "stroller", "slowWalk", "toilet");
        assertThat(n.params().slowWalking()).isTrue();
        assertThat(n.params().bufferMinutes()).isEqualTo(15);
    }

    @Test
    void unknownNeedIsRejectedWithTheList() {
        assertThatThrownBy(() -> normalizer().normalize(PlanRequest.empty().withNeeds(List.of("jetpack")), START))
                .isInstanceOf(PlanValidationException.class)
                .hasMessageContaining("Nieznane needs: jetpack")
                .hasMessageContaining("inductionLoop");
    }

    @Test
    void interestsBecomeCategoriesOrKeywords() {
        Normalized n = normalizer().normalize(PlanRequest.empty().withInterests(List.of("Koncert", "kino", "jazz", "  ")), START);

        assertThat(n.request().interests()).containsExactly("Koncert", "kino", "jazz");
        assertThat(n.params().interests()).extracting(PlanParams.Interest::category)
                .containsExactly(EventCategory.MUZYKA, EventCategory.FILM, null);
        assertThat(n.params().interests().get(2).keyword()).isEqualTo("jazz");
    }

    @Test
    void audienceChildrenAlsoMatchesFamilies() {
        PlanRequest request = new PlanRequest(null, null, null, null, null, null, null, null, List.of("UK", "en"),
                "dzieci", null, null);
        Normalized n = normalizer().normalize(request, null);

        assertThat(n.request().audience()).isEqualTo("dzieci");
        assertThat(n.params().audienceGroups()).containsExactly("dzieci", "rodziny");
        assertThat(n.request().lang()).containsExactly("uk", "en");
    }
}
