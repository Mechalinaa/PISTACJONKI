package pl.smartapp.backend.profiles.dto;

import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * POST /api/profiles/combined.
 *  - tylko profileIds: dowolne widoczne profile (mój, moi podopieczni, członkowie wspólnych grup);
 *  - groupId bez profileIds (lub z pustą listą): wszyscy członkowie grupy;
 *  - groupId + profileIds: podzbiór członków tej grupy (np. "tylko ja i dziecko").
 */
public record CombinedProfileRequest(
        @Size(max = 50) List<UUID> profileIds,
        UUID groupId
) {
}
