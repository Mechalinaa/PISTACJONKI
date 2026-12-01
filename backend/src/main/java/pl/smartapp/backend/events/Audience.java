package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Grupa docelowa - kolumny audience_*, bo po flagach filtrujemy (?audience=family|senior).
 * Uwaga: gdy wszystkie trzy kolumny są NULL, Hibernate wczyta cały obiekt jako null.
 * Mapper zamienia to z powrotem na obiekt z null-ami, zgodnie z kontraktem.
 */
@Embeddable
public record Audience(
        @Column(name = "audience_age_min") Integer ageMin,
        @Column(name = "audience_family_friendly") Boolean familyFriendly,
        @Column(name = "audience_senior_friendly") Boolean seniorFriendly
) {
}
