package pl.smartapp.backend.events;

/**
 * Odległość w linii prostej po sferze (bez PostGIS) - ta sama formuła co filtr radiusKm
 * w {@link EventSpecifications#withinRadius}, żeby distanceKm w odpowiedzi zgadzało się z filtrem.
 *
 * Publiczna, bo korzysta z niej też planner dnia (TravelEstimator) - jedna formuła odległości w całym API.
 *
 * Sferyczne prawo cosinusów: cos(kąt) = sin(φ1)sin(φ2) + cos(φ1)cos(φ2)cos(λ2 - λ1), odległość = R * kąt.
 */
public final class GeoDistance {

    static final double EARTH_RADIUS_KM = 6371.0;
    static final double DEG_TO_RAD = Math.PI / 180.0;

    private GeoDistance() {
    }

    /** Odległość w km zaokrąglona do 10 m (0.01 km) - większa dokładność nic nie mówi użytkownikowi. */
    public static double km(double lat1, double lng1, double lat2, double lng2) {
        double phi1 = lat1 * DEG_TO_RAD;
        double phi2 = lat2 * DEG_TO_RAD;
        double cosAngle = Math.sin(phi1) * Math.sin(phi2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.cos((lng2 - lng1) * DEG_TO_RAD);
        // Zaokrąglenia potrafią dać 1.0000000002 - acos poza [-1, 1] zwraca NaN.
        double angle = Math.acos(Math.max(-1.0, Math.min(1.0, cosAngle)));
        return Math.round(EARTH_RADIUS_KM * angle * 100.0) / 100.0;
    }
}
