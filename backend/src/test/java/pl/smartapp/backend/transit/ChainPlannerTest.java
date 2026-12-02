package pl.smartapp.backend.transit;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.LegStatus;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import pl.smartapp.backend.transit.TransitModels.TransitLeg;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Planowanie łańcuchowe bez OTP: wyszukiwanie połączeń podane jako funkcja (przejazd stałej długości). */
class ChainPlannerTest {

    private static final TransitPlace HOME = new TransitPlace("Dom", 54.38, 18.60);
    private static final TransitPlace THEATRE = new TransitPlace("Teatr", 54.35, 18.65);
    private static final TransitPlace OLIWA = new TransitPlace("Oliwa", 54.41, 18.56);

    private static OffsetDateTime t(String hhmm) {
        return OffsetDateTime.parse("2026-12-05T" + hhmm + ":00+01:00");
    }

    private static TransitItinerary ride(OffsetDateTime departure, int minutes) {
        TransitLeg tram = new TransitLeg("TRAM", "8", "Oliwa", "A", "B", 0, 0, 0, 0, departure, departure.plusMinutes(minutes),
                minutes, 3000, false, null, null);
        return new TransitItinerary(departure, departure.plusMinutes(minutes), minutes, 0, 0, 0, "Tramwaj 8", List.of(tram));
    }

    /** Przejazd trwa `minutes`; arrive-by daje dwa warianty (ostatni możliwy i 15 min wcześniej). */
    private static ChainPlanner.RouteSearch fixed(int minutes, List<String> calls) {
        return (from, to, time, arriveBy, count) -> {
            calls.add((arriveBy ? "arrive " : "depart ") + time.toLocalTime());
            if (arriveBy) {
                OffsetDateTime last = time.minusMinutes(minutes);
                return new OtpClient.Outcome(List.of(ride(last.minusMinutes(15), minutes), ride(last, minutes)), List.of());
            }
            return new OtpClient.Outcome(List.of(ride(time, minutes)), List.of());
        };
    }

    @Test
    void picksLatestDepartureThatStillArrivesWithBuffer() {
        List<String> calls = new ArrayList<>();
        ChainResult result = ChainPlanner.plan(HOME, "2026-12-05", List.of(
                new ChainPlanner.Stop("e1", "Teatrzyk", THEATRE, t("11:00"), t("12:00"), null),
                new ChainPlanner.Stop("e2", "Jarmark", OLIWA, t("16:00"), t("18:00"), null)), 5, null, fixed(20, calls));

        assertThat(result.allOnTime()).isTrue();
        assertThat(result.warnings()).isEmpty();
        assertThat(result.legs()).extracting(TransitModels.ChainLeg::status).containsExactly(LegStatus.OK, LegStatus.OK);
        assertThat(result.legs().get(0).route().itinerary().departure()).isEqualTo(t("10:35"));
        assertThat(result.legs().get(0).alternatives()).hasSize(1);
        assertThat(result.legs().get(0).slackMin()).isNull();
        assertThat(result.legs().get(1).slackMin()).isEqualTo(215); // 12:00 -> 15:35
        assertThat(calls).containsExactly("arrive 10:55", "arrive 15:55");
    }

    @Test
    void tooShortGapIsLateWithMinutesAndWarning() {
        ChainResult result = ChainPlanner.plan(HOME, "2026-12-05", List.of(
                new ChainPlanner.Stop("e1", "Teatrzyk", THEATRE, t("11:00"), t("12:00"), null),
                new ChainPlanner.Stop("e2", "Jarmark", OLIWA, t("12:10"), t("13:00"), null)), 5, null, fixed(30, new ArrayList<>()));

        assertThat(result.allOnTime()).isFalse();
        TransitModels.ChainLeg late = result.legs().get(1);
        assertThat(late.status()).isEqualTo(LegStatus.LATE);
        assertThat(late.lateMin()).isEqualTo(20); // odjazd 12:00, przyjazd 12:30, start 12:10
        assertThat(late.route().itinerary().departure()).isEqualTo(t("12:00"));
        assertThat(result.warnings()).singleElement().asString()
                .contains("nie zdążysz").contains("12:30").contains("spóźnienie 20 min");
    }

    @Test
    void justInTimeWithoutBufferIsOkWithWarning() {
        ChainResult result = ChainPlanner.plan(HOME, "2026-12-05", List.of(
                new ChainPlanner.Stop("e1", "Teatrzyk", THEATRE, t("11:00"), t("12:00"), null),
                new ChainPlanner.Stop("e2", "Jarmark", OLIWA, t("12:32"), null, null)), 5, null, fixed(30, new ArrayList<>()));

        assertThat(result.legs().get(1).status()).isEqualTo(LegStatus.OK);
        assertThat(result.allOnTime()).isTrue();
        assertThat(result.warnings()).singleElement().asString().contains("na styk");
    }

    @Test
    void availableFromRespectsMealBeforeEvent() {
        List<String> calls = new ArrayList<>();
        ChainResult result = ChainPlanner.plan(HOME, "2026-12-05", List.of(
                new ChainPlanner.Stop("e1", "Teatrzyk", THEATRE, t("11:00"), t("12:00"), null),
                // obiad do 15:50 -> arrive-by 15:55 wymaga odjazdu 15:35, za wcześnie -> odjazd po obiedzie
                new ChainPlanner.Stop("e2", "Jarmark", OLIWA, t("16:00"), null, t("15:50"))), 5, null, fixed(20, calls));

        assertThat(result.legs().get(1).status()).isEqualTo(LegStatus.LATE);
        assertThat(result.legs().get(1).lateMin()).isEqualTo(10);
        assertThat(calls).contains("depart 15:50");
    }

    @Test
    void samePlaceUnknownTimeAndNoRoute() {
        ChainPlanner.RouteSearch nothing = (from, to, time, arriveBy, count) ->
                new OtpClient.Outcome(List.of(), List.of("OUTSIDE_SERVICE_PERIOD"));
        ChainResult result = ChainPlanner.plan(HOME, "2026-12-05", List.of(
                new ChainPlanner.Stop("e0", "Obok domu", new TransitPlace("Dom", 54.3801, 18.6001), t("09:00"), t("10:00"), null),
                new ChainPlanner.Stop("e1", "Bez godziny", THEATRE, null, null, null),
                new ChainPlanner.Stop("e2", "Jarmark", OLIWA, t("16:00"), null, null)), 5, null, nothing);

        assertThat(result.legs()).extracting(TransitModels.ChainLeg::status)
                .containsExactly(LegStatus.SAME_PLACE, LegStatus.UNKNOWN_TIME, LegStatus.NO_ROUTE);
        assertThat(result.allOnTime()).isFalse();
        assertThat(result.warnings()).hasSize(2);
        assertThat(result.warnings().get(1)).contains("poza zakresem rozkładu");
    }

    @Test
    void dropsLongWalkOnlyWhenTransitExists() {
        TransitLeg walk = new TransitLeg("WALK", null, null, "A", "B", 0, 0, 0, 0, t("10:00"), t("11:07"), 67, 5000, false, null, null);
        TransitItinerary longWalk = new TransitItinerary(t("10:00"), t("11:07"), 67, 67, 5000, 0, "Pieszo", List.of(walk));
        TransitItinerary tram = ride(t("10:30"), 20);
        assertThat(OtpClient.dropLongWalks(List.of(longWalk, tram))).containsExactly(tram);
        assertThat(OtpClient.dropLongWalks(List.of(longWalk))).containsExactly(longWalk);
    }
}
