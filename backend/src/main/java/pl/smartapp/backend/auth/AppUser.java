package pl.smartapp.backend.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Konto (logowanie). Dane osoby (nazwa, zainteresowania, ograniczenia) są w profilu własnym (person_profile, SELF),
 * dzięki czemu podopieczni i użytkownicy mają ten sam model profilu.
 *
 * Uwaga: tej encji nie wolno logować (email, hash hasła) - dlatego brak @ToString / @Data.
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppUser {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    /** true tylko, gdy własność adresu potwierdził Google (sami nie wysyłamy maili weryfikacyjnych). */
    @Column(nullable = false)
    private boolean emailVerified;

    private String passwordHash;

    private String googleSub;

    private Instant healthDataConsentAt;

    /** false = konto zablokowane: logowanie zwraca 403 ACCOUNT_DISABLED, a wydane tokeny przestają działać (JwtConfig). */
    @Column(nullable = false)
    private boolean active;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public AppUser(String email) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.active = true;
    }

    public boolean hasHealthDataConsent() {
        return healthDataConsentAt != null;
    }
}
