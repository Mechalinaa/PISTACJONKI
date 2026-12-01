package pl.smartapp.backend.profiles;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Profil osoby - wspólny model dla użytkownika (SELF) i podopiecznego (DEPENDENT).
 * Członkami grup są właśnie profile, nie konta.
 *
 * Etykiety to zbiór kodów ze słownika (tabela profile_label). Typ etykiety (INTEREST/NEED/PREFERENCE)
 * bierzemy ze słownika, a nie trzymamy w profilu - jedno źródło prawdy.
 *
 * Uwaga: note i etykiety NEED to dane wrażliwe - brak @ToString, nie logujemy tej encji.
 */
@Entity
@Table(name = "person_profile")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PersonProfile {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ProfileKind kind;

    /** Właściciel profilu własnego (tylko SELF). */
    @Column(updatable = false)
    private UUID userId;

    /** Opiekun = twórca podopiecznego (tylko DEPENDENT). */
    @Column(updatable = false)
    private UUID guardianUserId;

    @Column(nullable = false)
    private String displayName;

    @Enumerated(EnumType.STRING)
    private Relation relation;

    private Integer birthYear;

    /** Zł na osobę; null = nie podano (to NIE znaczy 0). */
    private BigDecimal maxBudget;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private String[] languages = new String[0];

    private String note;

    @Column(nullable = false)
    private boolean needsVisibleToGroups;

    @ElementCollection
    @CollectionTable(name = "profile_label", joinColumns = @JoinColumn(name = "profile_id"))
    @Column(name = "label_code")
    @BatchSize(size = 50) // szczegóły grupy / profil połączony ładują etykiety wielu profili naraz
    private Set<String> labelCodes = new HashSet<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    static PersonProfile self(UUID userId, String displayName) {
        PersonProfile profile = new PersonProfile();
        profile.id = UUID.randomUUID();
        profile.kind = ProfileKind.SELF;
        profile.userId = userId;
        profile.displayName = displayName;
        return profile;
    }

    static PersonProfile dependent(UUID guardianUserId, String displayName, Relation relation) {
        PersonProfile profile = new PersonProfile();
        profile.id = UUID.randomUUID();
        profile.kind = ProfileKind.DEPENDENT;
        profile.guardianUserId = guardianUserId;
        profile.displayName = displayName;
        profile.relation = relation;
        return profile;
    }

    public boolean isDependent() {
        return kind == ProfileKind.DEPENDENT;
    }

    /** Konto, które zarządza profilem: właściciel (SELF) albo opiekun (DEPENDENT). */
    public UUID managingUserId() {
        return isDependent() ? guardianUserId : userId;
    }

    void replaceLabels(Set<String> codes) {
        labelCodes.clear();
        labelCodes.addAll(codes);
    }
}
