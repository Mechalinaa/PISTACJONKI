package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GeoDistanceTest {

    @Test
    void gdanskToGdynia() {
        // Gdańsk Główny -> Gdynia Główna, ok. 19.7 km w linii prostej.
        assertThat(GeoDistance.km(54.3557, 18.6439, 54.5203, 18.5300)).isEqualTo(19.73);
    }

    @Test
    void samePointIsZeroNotNaN() {
        // Dla tego samego punktu cosinus potrafi wyjść minimalnie > 1 - bez przycięcia acos dałby NaN.
        assertThat(GeoDistance.km(54.379, 18.610, 54.379, 18.610)).isZero();
    }
}
