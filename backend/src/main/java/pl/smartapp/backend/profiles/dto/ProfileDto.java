package pl.smartapp.backend.profiles.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Pełny profil - widzi go właściciel (profil własny) albo opiekun (podopieczny).
 *
 * @param labels               kody etykiet wszystkich typów (typ i nazwa: GET /api/labels)
 * @param age                  wyliczony z birthYear (rok bieżący - rok urodzenia), null gdy nie podano
 * @param needsVisibleToGroups tylko profil własny; u podopiecznego null (jego profil grupa widzi zawsze w całości)
 */
public record ProfileDto(
        UUID id,
        String kind,
        String displayName,
        String relation,
        Integer birthYear,
        Integer age,
        BigDecimal maxBudget,
        List<String> languages,
        List<String> labels,
        String note,
        Boolean needsVisibleToGroups,
        Instant createdAt,
        Instant updatedAt
) {
}
