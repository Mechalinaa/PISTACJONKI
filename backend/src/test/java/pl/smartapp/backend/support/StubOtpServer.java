package pl.smartapp.backend.support;

import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Atrapa OpenTripPlannera TYLKO do testów (prawdziwy OTP z grafem Trójmiasta jest za ciężki na CI).
 * Odpowiada w formacie GTFS GraphQL API (planConnection, serviceTimeRange) jak OTP 2.10:
 *  - latestArrival T: odjazd T-25 min, pieszo 5 min, tramwaj 8 przez 15 min, pieszo 5 min, przyjazd T;
 *  - earliestDeparture T: to samo od T (przyjazd T+25).
 * down = true -> 500 (OTP niedostępny). Format odpowiedzi sprawdza też test na żywym OTP (TransitLiveOtpTest).
 */
public final class StubOtpServer {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    public final AtomicBoolean down = new AtomicBoolean(false);
    public final AtomicInteger requests = new AtomicInteger();

    public StubOtpServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/otp/gtfs/v1", exchange -> {
            requests.incrementAndGet();
            String response;
            int status = 200;
            if (down.get()) {
                status = 500;
                response = "{}";
            } else {
                JsonNode request = JSON.readTree(exchange.getRequestBody().readAllBytes());
                response = answer(request);
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String answer(JsonNode request) {
        if (request.path("query").asString().contains("serviceTimeRange")) {
            return "{\"data\":{\"serviceTimeRange\":{\"start\":1796166000,\"end\":1797462000}}}";
        }
        JsonNode vars = request.path("variables");
        JsonNode dateTime = vars.path("dateTime");
        OffsetDateTime departure;
        if (dateTime.has("latestArrival")) {
            departure = OffsetDateTime.parse(dateTime.path("latestArrival").asString()).minusMinutes(25);
        } else {
            departure = OffsetDateTime.parse(dateTime.path("earliestDeparture").asString());
        }
        JsonNode origin = vars.path("origin").path("location").path("coordinate");
        JsonNode dest = vars.path("destination").path("location").path("coordinate");
        OffsetDateTime boardAt = departure.plusMinutes(5);
        OffsetDateTime alightAt = boardAt.plusMinutes(15);
        OffsetDateTime arrival = alightAt.plusMinutes(5);
        double oLat = origin.path("latitude").asDouble(), oLon = origin.path("longitude").asDouble();
        double dLat = dest.path("latitude").asDouble(), dLon = dest.path("longitude").asDouble();
        String legs = String.join(",",
                leg("WALK", null, "Start", oLat, oLon, "Przystanek A", 54.37, 18.61, departure, boardAt, 400),
                leg("TRAM", "8", "Przystanek A", 54.37, 18.61, "Przystanek B", 54.36, 18.63, boardAt, alightAt, 4000),
                leg("WALK", null, "Przystanek B", 54.36, 18.63, "Cel", dLat, dLon, alightAt, arrival, 350));
        return "{\"data\":{\"planConnection\":{\"routingErrors\":[],\"edges\":[{\"node\":{"
                + "\"start\":\"" + departure + "\",\"end\":\"" + arrival + "\",\"duration\":1500,"
                + "\"numberOfTransfers\":0,\"walkDistance\":750.0,\"walkTime\":600,\"legs\":[" + legs + "]}}]}}}";
    }

    private static String leg(String mode, String line, String fromName, double fromLat, double fromLon,
                              String toName, double toLat, double toLon, OffsetDateTime start, OffsetDateTime end,
                              int distance) {
        String route = line == null ? "null" : "{\"shortName\":\"" + line + "\",\"longName\":\"Linia " + line + "\"}";
        return "{\"mode\":\"" + mode + "\",\"duration\":" + (end.toEpochSecond() - start.toEpochSecond()) + ".0,"
                + "\"distance\":" + distance + ".0,\"realTime\":false,\"headsign\":" + (line == null ? "null" : "\"Oliwa\"") + ","
                + "\"start\":{\"scheduledTime\":\"" + start + "\",\"estimated\":null},"
                + "\"end\":{\"scheduledTime\":\"" + end + "\",\"estimated\":null},"
                + "\"from\":{\"name\":\"" + fromName + "\",\"lat\":" + fromLat + ",\"lon\":" + fromLon + "},"
                + "\"to\":{\"name\":\"" + toName + "\",\"lat\":" + toLat + ",\"lon\":" + toLon + "},"
                + "\"route\":" + route + ",\"legGeometry\":{\"points\":\"_p~iF~ps|U_ulLnnqC\"}}";
    }

    public void stop() {
        server.stop(0);
    }
}
