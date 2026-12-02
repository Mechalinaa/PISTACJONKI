package pl.smartapp.backend.transit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import pl.smartapp.backend.transit.TransitModels.TransitLeg;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;
import pl.smartapp.backend.transit.TransitModels.TransitStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Klient OpenTripPlanner 2 - GTFS GraphQL API (POST {otp}/otp/gtfs/v1, zapytanie planConnection).
 * OTP ma w grafie rozkład GTFS ZTM Gdańsk, sieć pieszą z OSM i opóźnienia na żywo z GTFS-RT (updater w router-config).
 *
 * Błędy:
 *  - OTP wyłączony (pusty adres), nie odpowiada, 5xx, błąd GraphQL -> TransitUnavailableException (503);
 *  - brak połączenia / poza zakresem rozkładu -> Outcome z pustą listą i kodami routingErrors z OTP.
 */
@Slf4j
public class OtpClient {

    public static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    /** Body GraphQL serializujemy sami - niezależnie od konwerterów RestClienta. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final String PATH = "/otp/gtfs/v1";

    static final String PLAN_QUERY = """
            query Plan($origin: PlanLabeledLocationInput!, $destination: PlanLabeledLocationInput!,
                       $dateTime: PlanDateTimeInput!, $first: Int) {
              planConnection(origin: $origin, destination: $destination, dateTime: $dateTime, first: $first) {
                routingErrors { code description }
                edges { node {
                  start end duration numberOfTransfers walkDistance walkTime
                  legs {
                    mode duration distance realTime headsign
                    start { scheduledTime estimated { time delay } }
                    end { scheduledTime estimated { time delay } }
                    from { name lat lon }
                    to { name lat lon }
                    route { shortName longName }
                    legGeometry { points }
                  }
                } }
              }
            }""";

    static final String STATUS_QUERY = "{ serviceTimeRange { start end } }";

    /** Wynik wyszukiwania: warianty (posortowane po odjeździe) albo kody błędów OTP (np. NO_TRANSIT_CONNECTION). */
    public record Outcome(List<TransitItinerary> itineraries, List<String> errorCodes) {
    }

    private final RestClient restClient;
    private final String baseUrl;

    public OtpClient(RestClient.Builder builder, String baseUrl) {
        this.restClient = builder.build();
        this.baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
    }

    public boolean configured() {
        return !baseUrl.isEmpty();
    }

    /**
     * @param time     arriveBy ? najpóźniejszy przyjazd : najwcześniejszy odjazd
     * @param count    ile wariantów (1-6)
     */
    public Outcome plan(TransitPlace from, TransitPlace to, OffsetDateTime time, boolean arriveBy, int count) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("origin", location(from));
        variables.put("destination", location(to));
        variables.put("dateTime", Map.of(arriveBy ? "latestArrival" : "earliestDeparture",
                time.atZoneSameInstant(ZONE).toOffsetDateTime().toString()));
        variables.put("first", Math.max(1, Math.min(6, count)));
        JsonNode data = graphQl(PLAN_QUERY, variables).path("planConnection");
        List<String> errors = new ArrayList<>();
        data.path("routingErrors").forEach(e -> errors.add(e.path("code").asString()));
        List<TransitItinerary> itineraries = new ArrayList<>();
        data.path("edges").forEach(edge -> itineraries.add(itinerary(edge.path("node"))));
        return new Outcome(dropLongWalks(itineraries), errors);
    }

    /**
     * OTP zawsze dokłada wariant „cała droga pieszo”. Gdy jest też komunikacja, a spacer trwa dłużej niż
     * {@value #MAX_WALK_ONLY_MIN} min, to tylko zaśmieca wybór - usuwamy go. Krótkie spacery zostają.
     */
    static List<TransitItinerary> dropLongWalks(List<TransitItinerary> itineraries) {
        boolean anyTransit = itineraries.stream().anyMatch(it -> it.legs().stream().anyMatch(l -> !l.walking()));
        return itineraries.stream()
                .filter(it -> !anyTransit || it.legs().stream().anyMatch(l -> !l.walking()) || it.durationMin() <= MAX_WALK_ONLY_MIN)
                .sorted(java.util.Comparator.comparing(TransitItinerary::departure,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .toList();
    }

    static final int MAX_WALK_ONLY_MIN = 25;

    public TransitStatus status() {
        if (!configured()) {
            return new TransitStatus(false, null, null, "Planer tras jest wyłączony (brak OTP_URL).");
        }
        try {
            JsonNode range = graphQl(STATUS_QUERY, Map.of()).path("serviceTimeRange");
            return new TransitStatus(true, epoch(range.path("start")), epoch(range.path("end")), null);
        } catch (TransitUnavailableException e) {
            return new TransitStatus(false, null, null, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- pomocnicze

    private JsonNode graphQl(String query, Map<String, Object> variables) {
        if (!configured()) {
            throw new TransitUnavailableException("Planer tras jest wyłączony (brak OTP_URL).");
        }
        String raw;
        try {
            raw = restClient.post().uri(baseUrl + PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JSON.writeValueAsString(Map.of("query", query, "variables", variables)))
                    .retrieve().body(String.class);
        } catch (RestClientException e) {
            log.warn("OTP niedostępny: {}", e.getMessage());
            throw new TransitUnavailableException("Planer tras (OpenTripPlanner) nie odpowiada.", e);
        }
        JsonNode body;
        try {
            body = raw == null ? null : JSON.readTree(raw);
        } catch (JacksonException e) {
            throw new TransitUnavailableException("Planer tras zwrócił niepoprawną odpowiedź.", e);
        }
        if (body == null) {
            throw new TransitUnavailableException("Planer tras zwrócił pustą odpowiedź.");
        }
        if (body.path("errors").isArray() && !body.path("errors").isEmpty() && body.path("data").isNull()) {
            String messages = body.path("errors").valueStream().map(e -> e.path("message").asString())
                    .collect(Collectors.joining("; "));
            log.warn("OTP GraphQL error: {}", messages);
            throw new TransitUnavailableException("Planer tras zwrócił błąd: " + messages);
        }
        return body.path("data");
    }

    private static Map<String, Object> location(TransitPlace place) {
        return Map.of("label", place.label() == null ? "" : place.label(),
                "location", Map.of("coordinate", Map.of("latitude", place.lat(), "longitude", place.lon())));
    }

    static TransitItinerary itinerary(JsonNode node) {
        List<TransitLeg> legs = new ArrayList<>();
        node.path("legs").forEach(leg -> legs.add(leg(leg)));
        int walkSeconds = node.path("walkTime").asInt(0);
        OffsetDateTime departure = time(node.path("start"));
        OffsetDateTime arrival = time(node.path("end"));
        if (departure == null && !legs.isEmpty()) {
            departure = legs.getFirst().start();
        }
        if (arrival == null && !legs.isEmpty()) {
            arrival = legs.getLast().end();
        }
        int transfers = node.path("numberOfTransfers").asInt(
                Math.max(0, (int) legs.stream().filter(l -> !l.walking()).count() - 1));
        return new TransitItinerary(departure, arrival, minutes(node.path("duration").asLong(0)),
                minutes(walkSeconds), (int) Math.round(node.path("walkDistance").asDouble(0)), transfers,
                summary(legs), legs);
    }

    private static TransitLeg leg(JsonNode leg) {
        String mode = leg.path("mode").asString("WALK");
        boolean walking = "WALK".equals(mode) || "BICYCLE".equals(mode);
        String line = walking ? null : nullIfBlank(leg.path("route").path("shortName").asString(null));
        OffsetDateTime start = legTime(leg.path("start"));
        OffsetDateTime end = legTime(leg.path("end"));
        Integer delay = null;
        JsonNode estimated = leg.path("start").path("estimated");
        if (!estimated.isMissingNode() && !estimated.isNull() && estimated.hasNonNull("delay")) {
            try {
                delay = (int) Duration.parse(estimated.path("delay").asString()).toMinutes();
            } catch (DateTimeParseException e) {
                delay = null;
            }
        }
        return new TransitLeg(mode, line, nullIfBlank(leg.path("headsign").asString(null)),
                placeName(leg.path("from")), placeName(leg.path("to")),
                leg.path("from").path("lat").asDouble(), leg.path("from").path("lon").asDouble(),
                leg.path("to").path("lat").asDouble(), leg.path("to").path("lon").asDouble(),
                start, end, minutes(leg.path("duration").asLong(0)), (int) Math.round(leg.path("distance").asDouble(0)),
                leg.path("realTime").asBoolean(false), delay, leg.path("legGeometry").path("points").asString(null));
    }

    /** "Tramwaj 8 → autobus 115" / "Pieszo". */
    static String summary(List<TransitLeg> legs) {
        List<String> parts = legs.stream().filter(l -> !l.walking())
                .map(l -> modeName(l.mode()) + (l.line() == null ? "" : " " + l.line())).toList();
        return parts.isEmpty() ? "Pieszo" : capitalize(String.join(" → ", parts));
    }

    public static String modeName(String mode) {
        return switch (mode) {
            case "TRAM" -> "tramwaj";
            case "BUS" -> "autobus";
            case "RAIL" -> "pociąg";
            case "FERRY" -> "tramwaj wodny";
            case "TROLLEYBUS" -> "trolejbus";
            case "WALK" -> "pieszo";
            default -> mode.toLowerCase(java.util.Locale.ROOT);
        };
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String placeName(JsonNode place) {
        String name = place.path("name").asString("");
        return switch (name) {
            case "", "Origin", "origin" -> "Start";
            case "Destination", "destination" -> "Cel";
            default -> name;
        };
    }

    /** Czas odcinka: szacowany (GTFS-RT), a gdy go nie ma - z rozkładu. */
    private static OffsetDateTime legTime(JsonNode node) {
        JsonNode estimated = node.path("estimated").path("time");
        OffsetDateTime time = time(estimated);
        return time != null ? time : time(node.path("scheduledTime"));
    }

    private static OffsetDateTime time(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return Instant.ofEpochMilli(node.asLong()).atZone(ZONE).toOffsetDateTime();
        }
        try {
            return OffsetDateTime.parse(node.asString()).atZoneSameInstant(ZONE).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static OffsetDateTime epoch(JsonNode seconds) {
        return seconds.isNumber() ? Instant.ofEpochSecond(seconds.asLong()).atZone(ZONE).toOffsetDateTime() : null;
    }

    private static int minutes(long seconds) {
        return (int) Math.round(seconds / 60.0);
    }

    private static String nullIfBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
