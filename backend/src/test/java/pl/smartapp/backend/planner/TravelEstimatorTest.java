package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.planner.TravelEstimator.Mode;
import pl.smartapp.backend.planner.TravelEstimator.Travel;

import static org.assertj.core.api.Assertions.assertThat;

class TravelEstimatorTest {

    // 0,005° szerokości ≈ 0,556 km w linii prostej -> droga ≈ 0,72 km
    private static final double LAT = 54.380;
    private static final double LNG = 18.600;

    @Test
    void shortDistanceIsWalkingAt4_5KmPerHour() {
        Travel travel = TravelEstimator.estimate(LAT, LNG, LAT + 0.005, LNG, false);

        assertThat(travel.mode()).isEqualTo(Mode.WALK);
        assertThat(travel.distanceKm()).isEqualTo(0.7);
        assertThat(travel.minutes()).isEqualTo(10); // 0,72 km / 4,5 km/h = 9,6 min -> w górę
        assertThat(travel.mapsUrl()).isEqualTo("https://www.google.com/maps/dir/?api=1"
                + "&origin=54.38000,18.60000&destination=54.38500,18.60000&travelmode=walking");
    }

    @Test
    void slowWalkingIs3KmPerHour() {
        Travel travel = TravelEstimator.estimate(LAT, LNG, LAT + 0.005, LNG, true);

        assertThat(travel.mode()).isEqualTo(Mode.WALK);
        assertThat(travel.minutes()).isEqualTo(15); // 0,72 / 3 * 60 = 14,5 -> 15
    }

    @Test
    void longerDistanceIsTransitWithWaitingTime() {
        // 0,03° ≈ 3,34 km w linii prostej -> droga ≈ 4,34 km
        Travel travel = TravelEstimator.estimate(LAT, LNG, LAT - 0.03, LNG, false);

        assertThat(travel.mode()).isEqualTo(Mode.TRANSIT);
        assertThat(travel.distanceKm()).isEqualTo(4.3);
        assertThat(travel.minutes()).isEqualTo(15 + 8); // 4,34 / 18 * 60 = 14,5 -> 15, + 8 min
        assertThat(travel.mapsUrl()).endsWith("travelmode=transit");
    }

    @Test
    void walkingLimitIsOnTheEstimatedRoute() {
        // 0,9 km w linii prostej -> 1,17 km drogi: jeszcze pieszo; 1,0 km -> 1,3 km: już komunikacją
        assertThat(TravelEstimator.estimate(LAT, LNG, LAT + 0.0081, LNG, false).mode()).isEqualTo(Mode.WALK);
        assertThat(TravelEstimator.estimate(LAT, LNG, LAT + 0.0090, LNG, false).mode()).isEqualTo(Mode.TRANSIT);
    }

    @Test
    void samePlaceIsZeroMinutes() {
        Travel travel = TravelEstimator.estimate(LAT, LNG, LAT + 0.0001, LNG, false);

        assertThat(travel.samePlace()).isTrue();
        assertThat(travel.minutes()).isZero();
    }
}
