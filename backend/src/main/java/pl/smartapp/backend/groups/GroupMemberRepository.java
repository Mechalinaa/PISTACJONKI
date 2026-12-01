package pl.smartapp.backend.groups;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Publiczne (używa go też moduł profiles: widoczność profili i profil połączony).
 * Zapytania modyfikujące wykonują się od razu w bazie (bulk), więc ich kolejność w serwisie jest kolejnością w SQL.
 */
public interface GroupMemberRepository extends JpaRepository<GroupMember, GroupMember.Key> {

    List<GroupMember> findByGroupIdOrderByJoinedAtAscProfileIdAsc(UUID groupId);

    List<GroupMember> findByProfileIdOrderByJoinedAtAsc(UUID profileId);

    Optional<GroupMember> findByGroupIdAndProfileId(UUID groupId, UUID profileId);

    boolean existsByGroupIdAndProfileId(UUID groupId, UUID profileId);

    long countByGroupId(UUID groupId);

    /** Czy dwa profile są razem w co najmniej jednej grupie. */
    @Query("""
            select count(m2) > 0 from GroupMember m1, GroupMember m2
            where m1.profileId = :profileA and m2.profileId = :profileB and m1.groupId = m2.groupId
            """)
    boolean shareAnyGroup(@Param("profileA") UUID profileA, @Param("profileB") UUID profileB);

    /** Podopieczni danego opiekuna, którzy są w grupie. */
    @Query("""
            select m.profileId from GroupMember m, PersonProfile p
            where p.id = m.profileId and m.groupId = :groupId and p.guardianUserId = :guardianUserId
            """)
    List<UUID> findDependentIdsInGroup(@Param("groupId") UUID groupId, @Param("guardianUserId") UUID guardianUserId);

    /** Prawdziwi użytkownicy (profile SELF) w kolejności dołączenia - kandydaci na nowego właściciela. */
    @Query("""
            select m from GroupMember m, PersonProfile p
            where p.id = m.profileId and m.groupId = :groupId
              and p.kind = pl.smartapp.backend.profiles.ProfileKind.SELF
            order by m.joinedAt asc, m.profileId asc
            """)
    List<GroupMember> findUserMembersByJoinOrder(@Param("groupId") UUID groupId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from GroupMember m where m.groupId = :groupId and m.profileId in :profileIds")
    int deleteMembers(@Param("groupId") UUID groupId, @Param("profileIds") Collection<UUID> profileIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update GroupMember m set m.role = pl.smartapp.backend.groups.GroupRole.OWNER
            where m.groupId = :groupId and m.profileId = :profileId
            """)
    int promoteToOwner(@Param("groupId") UUID groupId, @Param("profileId") UUID profileId);
}
