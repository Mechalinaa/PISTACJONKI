package pl.smartapp.backend.groups;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface UserGroupRepository extends JpaRepository<UserGroup, UUID> {

    Optional<UserGroup> findByInviteCode(String inviteCode);

    boolean existsByInviteCode(String inviteCode);
}
