package pl.smartapp.backend.groups.dto;

import java.time.Instant;

public record InviteCodeDto(
        String code,
        Instant expiresAt
) {
}
