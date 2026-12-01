package pl.smartapp.backend.profiles.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * GET /api/me - konto + profil własny. Email widzi tylko jego właściciel (nigdy inni członkowie grup).
 *
 * @param healthDataConsent false -> przed zapisem etykiety NEED frontend musi pokazać checkbox zgody
 */
public record MeDto(
        UUID id,
        String email,
        boolean hasPassword,
        boolean googleLinked,
        boolean healthDataConsent,
        Instant healthDataConsentAt,
        ProfileDto profile
) {
}
