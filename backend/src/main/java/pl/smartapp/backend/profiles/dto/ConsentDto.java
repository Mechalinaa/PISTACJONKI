package pl.smartapp.backend.profiles.dto;

import java.time.Instant;

public record ConsentDto(
        boolean healthDataConsent,
        Instant healthDataConsentAt
) {
}
