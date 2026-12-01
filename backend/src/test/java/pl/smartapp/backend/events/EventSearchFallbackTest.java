package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import pl.smartapp.backend.TestcontainersConfiguration;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Domyślne okno "dziś" i zastępstwo (fallback) na danych z mock_events.json.
 *
 * Wołamy search(filter, now) ze stałą chwilą "teraz" - wynik nie zależy od dnia, w którym uruchamiamy testy.
 * Mock: 12 wydarzeń 1.12, po jednym 2.12, 3.12, 4.12, trzy 5.12, potem nic.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EventSearchFallbackTest {

    private static final Instant BEFORE_MOCK_DATES = at("2026-11-20T12:00:00+01:00");

    @Autowired
    EventQueryService queryService;

    @Test
    void noTimeWindowMeansToday() {
        List<EventSearchResultDto> dec1 = queryService.search(EventFilter.empty(), at("2026-12-01T09:00:00+01:00"));
        assertThat(dec1).hasSize(12).noneMatch(EventSearchResultDto::fallback);

        List<EventSearchResultDto> dec2 = queryService.search(EventFilter.empty(), at("2026-12-02T09:00:00+01:00"));
        assertThat(ids(dec2)).containsExactly("mock-011");
    }

    @Test
    void emptyTodayFallsBackToNearestDayWithEvents() {
        // Główny scenariusz: frontend otwiera aplikację 30.11, dziś nic nie ma -> pokazujemy 1.12 z flagą.
        List<EventSearchResultDto> result = queryService.search(EventFilter.empty(), at("2026-11-30T10:00:00+01:00"));

        assertThat(result).hasSize(12).allMatch(EventSearchResultDto::fallback);
        assertThat(result.getFirst().event().id()).isEqualTo("mock-010");
    }

    @Test
    void fallbackKeepsOtherFilters() {
        // 2.12 nie ma teatru -> najbliższy dzień z teatrem po oknie to 5.12, a nie 3.12 (spacer).
        EventFilter filter = filter("2026-12-02T00:00:00+01:00", "2026-12-03T00:00:00+01:00", "teatr", null);

        List<EventSearchResultDto> result = queryService.search(filter, BEFORE_MOCK_DATES);

        assertThat(ids(result)).containsExactly("mock-014");
        assertThat(result).allMatch(EventSearchResultDto::fallback);
    }

    @Test
    void fallbackNeverShowsPastEvents() {
        // Okno w przeszłości, "teraz" = 1.12 19:30. Zastępstwo to 1.12, ale tylko to, co jeszcze trwa lub się zacznie:
        // znikają wydarzenia zakończone przed 19:30 (np. mock-010 do 18:00, mock-018 do 18:30).
        EventFilter filter = filter("2026-11-01T00:00:00+01:00", "2026-11-02T00:00:00+01:00", null, null);

        List<EventSearchResultDto> result = queryService.search(filter, at("2026-12-01T19:30:00+01:00"));

        assertThat(ids(result)).containsExactly("mock-008", "mock-006", "mock-003", "mock-017", "mock-007");
        assertThat(result).allMatch(EventSearchResultDto::fallback);
    }

    @Test
    void fallbackRespectsLimit() {
        EventFilter filter = filter("2026-11-30T00:00:00+01:00", "2026-12-01T00:00:00+01:00", null, 2);

        assertThat(ids(queryService.search(filter, BEFORE_MOCK_DATES))).containsExactly("mock-010", "mock-001");
    }

    @Test
    void nothingAfterWindowGivesEmptyListWithoutFallback() {
        EventFilter filter = filter("2026-12-06T00:00:00+01:00", "2026-12-07T00:00:00+01:00", null, null);

        assertThat(queryService.search(filter, BEFORE_MOCK_DATES)).isEmpty();
    }

    @Test
    void openEndedWindowHasNoFallback() {
        // Bez "to" nie ma "dni po oknie" - pusty wynik zostaje pusty.
        EventFilter filter = filter("2026-12-06T00:00:00+01:00", null, null, null);

        assertThat(queryService.search(filter, BEFORE_MOCK_DATES)).isEmpty();
    }

    private static EventFilter filter(String from, String to, String category, Integer limit) {
        return new EventFilter(
                from == null ? null : OffsetDateTime.parse(from),
                to == null ? null : OffsetDateTime.parse(to),
                category == null ? null : List.of(EventCategory.fromValue(category)),
                null, null, null, null, null, null, null, null, null, null, null, limit);
    }

    private static List<String> ids(List<EventSearchResultDto> results) {
        return results.stream().map(r -> r.event().id()).toList();
    }

    private static Instant at(String dateTime) {
        return OffsetDateTime.parse(dateTime).toInstant();
    }
}
