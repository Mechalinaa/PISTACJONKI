package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Grupa docelowa - kolumny audience_*, bo po nich filtrujemy (?audience=...).
 *
 * groups to znormalizowane grupy ze źródła (dzieci, mlodziez, dorosli, seniorzy, rodziny, gluchi);
 * pusta tablica = źródło nie podaje grup (nie "dla nikogo").
 * Kolumna audience_groups jest NOT NULL, więc Hibernate zawsze wczyta obiekt Audience
 * (a nie null, jak bywało, gdy wszystkie kolumny audience_* były NULL).
 */
@Embeddable
public record Audience(
        @Column(name = "audience_age_min") Integer ageMin,
        @Column(name = "audience_family_friendly") Boolean familyFriendly,
        @Column(name = "audience_senior_friendly") Boolean seniorFriendly,
        @JdbcTypeCode(SqlTypes.ARRAY) @Column(name = "audience_groups", nullable = false) String[] groups
) {
}
