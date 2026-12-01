package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.GeoDistance;

import java.util.Locale;

/**
 * Szacunek dojazdu między dwoma punktami - bez zewnętrznego API tras, więc ZAWSZE oznaczony jako szacunek.
 *
 *  - droga = odległość w linii prostej (GeoDistance) x 1,3 (ulice nie biegną po prostej),
 *  - droga <= 1,2 km: pieszo 4,5 km/h (3 km/h przy lasce, wózku albo małych dzieciach),
 *  - dalej: komunikacja miejska 18 km/h średnio + 8 min na dojście do przystanku i czekanie,
 *  - ten sam punkt (< 50 m w linii prostej): 0 min, bez osobnego odcinka w planie.
 * Minuty zaokrąglamy w górę - lepiej przyjść chwilę wcześniej.
 */
public final class TravelEstimator {

    static final double ROUTE_FACTOR = 1.3;
    static final double WALK_MAX_KM = 1.2;
    static final double WALK_KMH = 4.5;
    static final double SLOW_WALK_KMH = 3.0;
    static final double TRANSIT_KMH = 18.0;
    static final int TRANSIT_OVERHEAD_MIN = 8;
    static final double SAME_PLACE_KM = 0.05;

    public enum Mode {
        WALK("walk", "walking", "pieszo"),
        TRANSIT("transit", "transit", "komunikacją");

        private final String value;
        private final String googleTravelMode;
        private final String spoken;

        Mode(String value, String googleTravelMode, String spoken) {
            this.value = value;
            this.googleTravelMode = googleTravelMode;
            this.spoken = spoken;
        }

        @com.fasterxml.jackson.annotation.JsonValue
        public String value() {
            return value;
        }

        public String spoken() {
            return spoken;
        }
    }

    /** distanceKm = szacowana droga (po x1,3), zaokrąglona do 0,1 km. */
    public record Travel(Mode mode, double distanceKm, int minutes, String mapsUrl) {

        public boolean samePlace() {
            return minutes == 0;
        }
    }

    private TravelEstimator() {
    }

    public static Travel estimate(double fromLat, double fromLng, double toLat, double toLng, boolean slowWalking) {
        double straightKm = GeoDistance.km(fromLat, fromLng, toLat, toLng);
        if (straightKm < SAME_PLACE_KM) {
            return new Travel(Mode.WALK, 0, 0, mapsUrl(fromLat, fromLng, toLat, toLng, Mode.WALK));
        }
        double routeKm = straightKm * ROUTE_FACTOR;
        Mode mode;
        int minutes;
        if (routeKm <= WALK_MAX_KM) {
            mode = Mode.WALK;
            minutes = (int) Math.ceil(routeKm / (slowWalking ? SLOW_WALK_KMH : WALK_KMH) * 60);
        } else {
            mode = Mode.TRANSIT;
            minutes = (int) Math.ceil(routeKm / TRANSIT_KMH * 60) + TRANSIT_OVERHEAD_MIN;
        }
        return new Travel(mode, Math.round(routeKm * 10) / 10.0, Math.max(1, minutes),
                mapsUrl(fromLat, fromLng, toLat, toLng, mode));
    }

    /** Link Google Maps z trasą (oficjalny format "Maps URLs", bez klucza API). */
    static String mapsUrl(double fromLat, double fromLng, double toLat, double toLng, Mode mode) {
        return String.format(Locale.ROOT,
                "https://www.google.com/maps/dir/?api=1&origin=%.5f,%.5f&destination=%.5f,%.5f&travelmode=%s",
                fromLat, fromLng, toLat, toLng, mode.googleTravelMode);
    }
}
