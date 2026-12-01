package pl.smartapp.backend.groups.dto;

import java.time.Instant;
import java.util.UUID;

/** Element listy GET /api/groups. myRole = rola profilu własnego zalogowanego użytkownika. */
public record GroupSummaryDto(
        UUID id,
        String name,
        String myRole,
        long memberCount,
        Instant createdAt
) {
}
