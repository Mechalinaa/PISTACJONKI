package pl.smartapp.backend.transit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Geokodowanie Nominatim (OpenStreetMap). Zasady publicznej instancji: własny User-Agent, najwyżej 1 zapytanie/s,
 * wyniki w pamięci - dlatego zapytania są serializowane i zapamiętywane (także "nie znaleziono").
 * Wyniki są ograniczone do prostokąta Trójmiasta (bounded=1), więc "Długa 1" nie trafi do innego miasta.
 * Do Nominatim trafia wyłącznie wpisany adres - bez danych użytkownika.
 */
@Slf4j
class NominatimGeocoder implements Geocoder {

    static final String VIEWBOX = "18.30,54.62,18.95,54.25";
    private static final int MAX_CACHE = 5_000;

    private final RestClient restClient;
    private final String baseUrl;
    private final String userAgent;
    private final Map<String, Optional<TransitPlace>> cache = new ConcurrentHashMap<>();
    private long lastCallMillis;

    NominatimGeocoder(RestClient.Builder builder, String baseUrl, String userAgent) {
        this.restClient = builder.build();
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.userAgent = userAgent;
    }

    @Override
    public Optional<TransitPlace> geocode(String query) {
        String key = query.strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        Optional<TransitPlace> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Optional<TransitPlace> result = fetch(query.strip());
        if (cache.size() < MAX_CACHE) {
            cache.put(key, result);
        }
        return result;
    }

    private synchronized Optional<TransitPlace> fetch(String query) {
        throttle();
        String uri = UriComponentsBuilder.fromUriString(baseUrl + "/search")
                .queryParam("format", "jsonv2")
                .queryParam("q", query)
                .queryParam("countrycodes", "pl")
                .queryParam("viewbox", VIEWBOX)
                .queryParam("bounded", 1)
                .queryParam("limit", 1)
                .queryParam("accept-language", "pl")
                .encode().toUriString();
        try {
            JsonNode body = restClient.get().uri(URI.create(uri)).header("User-Agent", userAgent)
                    .retrieve().body(JsonNode.class);
            if (body == null || !body.isArray() || body.isEmpty()) {
                return Optional.empty();
            }
            JsonNode first = body.get(0);
            String label = first.path("name").asString("");
            if (label.isBlank()) {
                label = query;
            }
            return Optional.of(new TransitPlace(label, Double.parseDouble(first.path("lat").asString()),
                    Double.parseDouble(first.path("lon").asString())));
        } catch (RestClientException | NumberFormatException e) {
            log.warn("Geokodowanie niedostępne: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private void throttle() {
        long wait = lastCallMillis + 1_000 - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastCallMillis = System.currentTimeMillis();
    }
}
