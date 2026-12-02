package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.agent.AgentDtos.AgentEvent;
import pl.smartapp.backend.agent.AgentDtos.SearchResponse;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.planner.InMemoryEvents;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Serwis agenta bez bazy: EventQueryService jest zastąpiony filtrem w pamięci, który odtwarza
 * semantykę EventSpecifications (okno "trwa w [from, to)", promień, free). Dzięki temu sprawdzamy
 * okno czasu, sortowanie i puste wyniki bez Dockera - także na prawdziwych danych (zamrożona migawka events_gak.json, InMemoryEvents.FIXTURE_DATA).
 * "Teraz" = wtorek 2026-12-01 12:00 w Warszawie.
 */
class AgentEventServiceTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock NOON = Clock.fixed(Instant.parse("2026-12-01T11:00:00Z"), ZoneId.of("UTC"));

    @Test
    void dateOnlyEventOfTodayStaysInTheResultsAndGoesLast() {
        List<EventDto> data = List.of(
                TestEvents.event("date-only", "2026-12-01T00:00:00+01:00", null, false),
                TestEvents.event("evening", "2026-12-01T18:00:00+01:00", "2026-12-01T19:00:00+01:00", true),
                TestEvents.event("finished", "2026-12-01T09:00:00+01:00", "2026-12-01T10:00:00+01:00", true),
                TestEvents.event("afternoon", "2026-12-01T15:30:00+01:00", null, true));

        SearchResponse response = service(data).search(AgentSearchParams.empty());

        assertThat(response.events()).extracting(AgentEvent::id).containsExactly("afternoon", "evening", "date-only");
        assertThat(response.events().get(2).when()).isEqualTo("wtorek 1 grudnia, godzina: brak danych");
        assertThat(response.query().from()).isEqualTo("12:00");
        assertThat(response.query().to()).isEqualTo("24:00");
    }

    @Test
    void sameHourIsOrderedByDistanceFromStart() {
        // Oba o 17:xx; "near" jest bliżej środka Zaspy, choć zaczyna się później.
        List<EventDto> data = List.of(
                TestEvents.event("far", "2026-12-01T17:00:00+01:00", null, true, 54.40, 18.66),
                TestEvents.event("near", "2026-12-01T17:30:00+01:00", null, true, 54.395, 18.603),
                TestEvents.event("earlier", "2026-12-01T16:00:00+01:00", null, true, 54.41, 18.64));

        SearchResponse response = service(data).search(params("today", "zaspa", null));

        assertThat(response.events()).extracting(AgentEvent::id).containsExactly("earlier", "near", "far");
        assertThat(response.events().get(1).distanceKm()).isLessThan(response.events().get(2).distanceKm());
        assertThat(response.query().start()).isEqualTo("Zaspa");
    }

    @Test
    void emptyResultExplainsWhatToRelaxWithoutInventingAlternatives() {
        SearchResponse response = service(List.of()).search(params("today", "Orunia", "true"));

        assertThat(response.count()).isZero();
        assertThat(response.events()).isEmpty();
        assertThat(response.note()).contains("Brak wyników w promieniu 5 km").contains("radiusKm=10")
                .contains("bez filtra ceny").contains("inny dzień");
    }

    @Test
    void unknownDistrictReturnsDidYouMeanWithoutSearching() {
        SearchResponse response = service(List.of()).search(params("today", "Zaspie", null));

        assertThat(response.count()).isZero();
        assertThat(response.didYouMean()).contains("Zaspa");
        assertThat(response.note()).contains("Zaspie");
    }

    @Test
    void limitCutsTheListButTotalFoundTellsHowManyMatched() {
        List<EventDto> data = new ArrayList<>();
        for (int h = 13; h <= 20; h++) {
            data.add(TestEvents.event("e" + h, "2026-12-01T" + h + ":00:00+01:00", null, true));
        }
        AgentSearchParams p = new AgentSearchParams(null, null, null, null, null, null, null, null, null, null,
                null, null, null, "3", null);

        SearchResponse response = service(data).search(p);

        assertThat(response.count()).isEqualTo(3);
        assertThat(response.totalFound()).isEqualTo(8);
    }

    // ---------------------------------------------------------------- prawdziwe dane GAK

    @Test
    void realGakData_ZaspaToday() throws Exception {
        SearchResponse response = service(gakEvents()).search(params("today", "Zaspa", null));
        System.out.println("GAK / dziś / Zaspa:\n" + pretty(response));

        assertThat(response.events()).allSatisfy(e -> assertThat(e.when()).doesNotContain("00:00"));
        assertThat(response.events()).allSatisfy(e -> assertThat(e.distanceKm()).isLessThanOrEqualTo(5.0));
    }

    @Test
    void realGakData_OruniaWednesdayFree() throws Exception {
        SearchResponse response = service(gakEvents()).search(params("2026-12-02", "orunia", "true"));
        System.out.println("GAK / środa / Orunia / bezpłatne:\n" + pretty(response));

        assertThat(response.events()).extracting(AgentEvent::id).contains("gak-29563-2026-12-02");
        assertThat(response.events()).allSatisfy(e -> assertThat(e.price()).isEqualTo("bezpłatne"));
    }

    @Test
    void realGakData_WrzeszczFridayShowsDateOnlyEventHonestly() throws Exception {
        SearchResponse response = service(gakEvents()).search(params("2026-12-04", "Wrzeszcz", null));
        System.out.println("GAK / piątek / Wrzeszcz:\n" + pretty(response));

        AgentEvent dateOnly = response.events().stream().filter(e -> e.id().equals("gak-33876")).findFirst().orElseThrow();
        assertThat(dateOnly.timeKnown()).isFalse();
        assertThat(dateOnly.when()).contains("godzina: brak danych").doesNotContain("00:00");
        assertThat(dateOnly.price()).isEqualTo("0–15 zł");
    }

    // ---------------------------------------------------------------- pomocnicze

    private static AgentEventService service(List<EventDto> data) {
        EventQueryService events = mock(EventQueryService.class);
        when(events.search(any())).thenAnswer(inv -> inMemory(data, inv.getArgument(0)));
        AgentQueryParser parser = new AgentQueryParser(NOON, WARSAW, new DistrictResolver(new DistrictCatalog()));
        return new AgentEventService(events, parser);
    }

    /** Ta sama semantyka co EventSpecifications (tylko filtry używane w tych testach). */
    private static List<EventSearchResultDto> inMemory(List<EventDto> data, EventFilter f) {
        return data.stream()
                .filter(e -> f.from() == null || (e.end() != null ? e.end().isAfter(f.from()) : !e.start().isBefore(f.from())))
                .filter(e -> f.to() == null || e.start().isBefore(f.to()))
                .filter(e -> f.free() == null || f.free().equals(e.price().isFree()))
                // jak EventSpecifications: mieści się w budżecie albo darmowe; nieznana cena zależy od includeUnknownPrice
                .filter(e -> f.maxPrice() == null
                        || Boolean.TRUE.equals(e.price().isFree())
                        || (e.price().min() != null && e.price().min().compareTo(f.maxPrice()) <= 0)
                        || (e.price().min() == null && !Boolean.FALSE.equals(f.includeUnknownPrice())))
                .filter(e -> !f.hasGeoFilter() || (e.venue().lat() != null && e.venue().lng() != null
                        && haversine(f.lat(), f.lng(), e.venue().lat(), e.venue().lng()) <= f.radiusKm()))
                .sorted((a, b) -> a.start().compareTo(b.start()))
                .map(e -> new EventSearchResultDto(e, null, false))
                .toList();
    }

    private static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * 6371.0 * Math.asin(Math.sqrt(a));
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static List<EventDto> gakEvents() {
        JsonNode root = JSON.readTree(new File(InMemoryEvents.FIXTURE_DATA + "events_gak.json"));
        List<EventDto> result = new ArrayList<>();
        for (JsonNode node : root.get("events")) {
            result.add(JSON.treeToValue(node, EventDto.class));
        }
        return result;
    }

    private static String pretty(Object value) {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value);
    }

    private static AgentSearchParams params(String date, String district, String free) {
        return new AgentSearchParams(date, null, null, district, null, null, null, null, free, null,
                null, null, null, null, null);
    }
}
