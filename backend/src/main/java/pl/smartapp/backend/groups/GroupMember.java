package pl.smartapp.backend.groups;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Członkostwo profilu osoby (nie konta!) w grupie.
 * Bez relacji JPA do encji - zmiany członkostw robimy zapytaniami w repozytorium,
 * żeby kolejność operacji (najpierw usuń, potem nadaj OWNER) była jawna i zgodna z indeksem "jeden OWNER".
 */
@Entity
@Table(name = "group_member")
@IdClass(GroupMember.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GroupMember {

    @Id
    private UUID groupId;

    @Id
    private UUID profileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GroupRole role;

    @Column(nullable = false)
    private Instant joinedAt;

    GroupMember(UUID groupId, UUID profileId, GroupRole role, Instant joinedAt) {
        this.groupId = groupId;
        this.profileId = profileId;
        this.role = role;
        this.joinedAt = joinedAt;
    }

    public boolean isOwner() {
        return role == GroupRole.OWNER;
    }

    @EqualsAndHashCode
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Key implements Serializable {
        private UUID groupId;
        private UUID profileId;
    }
}
