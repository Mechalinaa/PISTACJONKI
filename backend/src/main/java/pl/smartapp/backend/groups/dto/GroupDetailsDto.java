package pl.smartapp.backend.groups.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * GET /api/groups/{id}.
 *
 * @param invite aktywny kod zaproszenia - tylko dla właściciela (null dla członków i gdy kodu brak / wygasł)
 */
public record GroupDetailsDto(
        UUID id,
        String name,
        String myRole,
        Instant createdAt,
        InviteCodeDto invite,
        List<GroupMemberDto> members
) {
}
