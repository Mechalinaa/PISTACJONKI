package pl.smartapp.backend.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.events.EventImportLogRepository.LastImport;
import pl.smartapp.backend.events.EventRepository.SourceStats;
import pl.smartapp.backend.events.dto.EventSourceDto;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * GET /api/events/sources: ile wydarzeń mamy z każdego źródła i jak świeże są dane.
 * Źródło pojawia się, jeśli ma wydarzenia w bazie albo był z niego import (np. pusta paczka z allowEmpty).
 */
@Service
@Transactional(readOnly = true)
public class EventSourcesService {

    private final EventRepository repository;
    private final EventImportLogRepository logRepository;
    private final Clock clock;
    private final ZoneId zone;

    EventSourcesService(EventRepository repository, EventImportLogRepository logRepository, Clock clock,
                        @Value("${app.time-zone}") ZoneId zone) {
        this.repository = repository;
        this.logRepository = logRepository;
        this.clock = clock;
        this.zone = zone;
    }

    public List<EventSourceDto> list() {
        Map<String, SourceStats> stats = repository.sourceStats(clock.instant()).stream()
                .collect(Collectors.toMap(SourceStats::getSource, Function.identity()));
        Map<String, Instant> lastImports = logRepository.lastImports().stream()
                .collect(Collectors.toMap(LastImport::getSource, LastImport::getLastImportedAt));

        TreeSet<String> sources = new TreeSet<>(stats.keySet());
        sources.addAll(lastImports.keySet());

        return sources.stream().map(source -> {
            SourceStats s = stats.get(source);
            Instant lastImported = lastImports.getOrDefault(source, s == null ? null : s.getLastUpdatedAt());
            return s == null
                    ? new EventSourceDto(source, null, 0, 0, null, toOffset(lastImported))
                    : new EventSourceDto(source, s.getName(), s.getCount(), s.getUpcomingCount(),
                    toOffset(s.getLastFetchedAt()), toOffset(lastImported));
        }).toList();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : instant.atZone(zone).toOffsetDateTime();
    }
}
