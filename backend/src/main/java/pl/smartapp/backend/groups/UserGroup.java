package pl.smartapp.backend.groups;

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

/** Grupa osób (rodzina, znajomi). Tabela user_group, bo GROUP jest zarezerwowane w SQL. */
@Entity
@Table(name = "user_group")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserGroup {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    /** Aktywny kod zaproszenia; nowy kod nadpisuje stary, więc stary od razu przestaje działać. */
    private String inviteCode;

    private Instant inviteCodeExpiresAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    UserGroup(String name) {
        this.id = UUID.randomUUID();
        this.name = name;
    }
}
