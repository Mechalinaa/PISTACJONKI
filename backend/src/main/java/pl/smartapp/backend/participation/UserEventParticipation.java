package pl.smartapp.backend.participation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * „Wybieram się”: użytkownik deklaruje udział w wydarzeniu. Para (user, event) jest unikalna w bazie.
 * Relacje trzymamy jako id (jak person_profile.user_id) - serwis nie potrzebuje całych encji.
 */
@Entity
@Table(name = "user_event_participations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserEventParticipation {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Column(nullable = false, updatable = false)
    private String eventId;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public UserEventParticipation(UUID userId, String eventId) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.eventId = eventId;
    }
}
