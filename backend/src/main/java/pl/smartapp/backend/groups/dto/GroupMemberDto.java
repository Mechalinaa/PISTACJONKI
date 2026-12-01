package pl.smartapp.backend.groups.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Członek grupy z regułami widoczności (docs/PROFILES_API.md, "Zasady widoczności"):
 *  - visibility FULL: mój profil, mój podopieczny albo dowolny podopieczny w grupie - cały profil;
 *  - visibility LIMITED: profil własny innego użytkownika - zainteresowania, preferencje, języki, wiek;
 *    needs tylko gdy właściciel włączył needsVisibleToGroups (inaczej needs = null, needsHidden = true);
 *    maxBudget i note zawsze null.
 *
 * @param guardianProfileId u podopiecznego: id profilu własnego opiekuna (jest w tej samej grupie); u SELF null
 * @param mine              true = mogę edytować ten profil (mój profil własny albo mój podopieczny)
 */
public record GroupMemberDto(
        UUID profileId,
        String displayName,
        String kind,
        String relation,
        Integer age,
        String role,
        Instant joinedAt,
        UUID guardianProfileId,
        boolean mine,
        String visibility,
        List<String> interests,
        List<String> preferences,
        List<String> needs,
        boolean needsHidden,
        List<String> languages,
        BigDecimal maxBudget,
        String note
) {
}
