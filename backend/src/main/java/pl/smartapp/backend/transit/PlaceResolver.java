package pl.smartapp.backend.transit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.EventNotFoundException;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;

import java.util.Optional;

/**
 * Zamienia wejście trasy (współrzędne z geolokalizacji, wydarzenie z bazy, adres albo nazwa dzielnicy) na punkt.
 * Kolejność: współrzędne -> wydarzenie (miejsce z bazy, a gdy nie ma współrzędnych - geokodowany adres)
 * -> dzielnica / węzeł z katalogu (bez sieci) -> geokoder (Nominatim, tylko Trójmiasto).
 * Niczego nie zgadujemy: nie znaleziono = 422 PLACE_NOT_FOUND ze zdaniem do pokazania.
 */
@Service
public class PlaceResolver {

    /** Trójmiasto z okolicą - poza tym prostokątem graf OTP i tak nie ma sieci. */
    static final double MIN_LAT = 54.25, MAX_LAT = 54.62, MIN_LON = 18.30, MAX_LON = 18.95;

    /** Wejście API: jedno z (lat+lon), eventId, address. label = opcjonalna nazwa do pokazania. */
    public record PlaceInput(String eventId, String address, Double lat, Double lon, String label) {
    }

    private final EventQueryService events;
    private final DistrictResolver districts;
    private final Geocoder geocoder;

    PlaceResolver(EventQueryService events, DistrictResolver districts, Geocoder geocoder) {
        this.events = events;
        this.districts = districts;
        this.geocoder = geocoder;
    }

    public TransitPlace resolve(PlaceInput input, String role) {
        if (input == null) {
            throw ApiException.badRequest("PLACE_REQUIRED", "Podaj " + role + ": adres, wydarzenie albo lokalizację.");
        }
        if (input.lat() != null && input.lon() != null) {
            requireInArea(input.lat(), input.lon(), role);
            return new TransitPlace(blank(input.label()) ? "Twoja lokalizacja" : input.label().strip(), input.lat(), input.lon());
        }
        if (!blank(input.eventId())) {
            return forEvent(input.eventId().strip());
        }
        if (!blank(input.address())) {
            return address(input.address().strip()).orElseThrow(() -> notFound(input.address().strip()));
        }
        throw ApiException.badRequest("PLACE_REQUIRED", "Podaj " + role + ": adres, wydarzenie albo lokalizację.");
    }

    /** Miejsce wydarzenia: współrzędne z bazy, a gdy ich nie ma - adres z geokodera. */
    public TransitPlace forEvent(String eventId) {
        EventDto event;
        try {
            event = events.getById(eventId);
        } catch (EventNotFoundException e) {
            throw ApiException.notFound("Nie ma wydarzenia " + eventId + ".");
        }
        return forEvent(event).orElseThrow(() -> ApiException.of(HttpStatus.UNPROCESSABLE_CONTENT, "PLACE_NOT_FOUND",
                "Wydarzenie „" + event.title() + "” nie ma znanej lokalizacji – nie da się wyznaczyć trasy."));
    }

    public Optional<TransitPlace> forEvent(EventDto event) {
        EventDto.VenueDto venue = event.venue();
        String label = venue.name() != null && !venue.name().isBlank() ? venue.name() : event.title();
        if (venue.lat() != null && venue.lng() != null) {
            return Optional.of(new TransitPlace(label, venue.lat(), venue.lng()));
        }
        if (!blank(venue.address())) {
            return geocoder.geocode(venue.address()).map(p -> new TransitPlace(label, p.lat(), p.lon()));
        }
        return Optional.empty();
    }

    public Optional<TransitPlace> address(String text) {
        if (districts.resolve(text) instanceof DistrictResolver.Match match) {
            return Optional.of(new TransitPlace(match.label(), match.lat(), match.lng()));
        }
        return geocoder.geocode(text).map(p -> new TransitPlace(text, p.lat(), p.lon()));
    }

    static void requireInArea(double lat, double lon, String role) {
        if (lat < MIN_LAT || lat > MAX_LAT || lon < MIN_LON || lon > MAX_LON) {
            throw ApiException.of(HttpStatus.UNPROCESSABLE_CONTENT, "OUTSIDE_AREA",
                    "Punkt (" + role + ") jest poza Trójmiastem – planer tras obejmuje komunikację ZTM Gdańsk.");
        }
    }

    private static ApiException notFound(String text) {
        return ApiException.of(HttpStatus.UNPROCESSABLE_CONTENT, "PLACE_NOT_FOUND",
                "Nie znaleziono adresu „" + text + "” w Trójmieście. Podaj ulicę z numerem albo nazwę dzielnicy.");
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
