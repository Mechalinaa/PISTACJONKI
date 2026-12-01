package pl.smartapp.backend.profiles;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.smartapp.backend.common.error.ApiException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PersonProfileRepository extends JpaRepository<PersonProfile, UUID> {

    Optional<PersonProfile> findByUserId(UUID userId);

    List<PersonProfile> findByGuardianUserIdOrderByCreatedAtAscIdAsc(UUID guardianUserId);

    Optional<PersonProfile> findByIdAndGuardianUserId(UUID id, UUID guardianUserId);

    long countByGuardianUserId(UUID guardianUserId);

    /** Profil własny zalogowanego użytkownika. Brak = konto usunięte -> 401 (patrz AppUserRepository#requireById). */
    default PersonProfile requireSelf(UUID userId) {
        return findByUserId(userId).orElseThrow(() ->
                ApiException.unauthorized("ACCOUNT_NOT_FOUND", "Konto nie istnieje. Zaloguj się ponownie."));
    }

    /**
     * Wycofanie zgody zdrowotnej: usuwa etykiety NEED z profilu własnego i wszystkich podopiecznych konta.
     * clearAutomatically - encje w kontekście mają po tym nieaktualne kolekcje etykiet.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            DELETE FROM profile_label pl
            USING person_profile p, label l
            WHERE pl.profile_id = p.id
              AND pl.label_code = l.code
              AND l.type = 'NEED'
              AND (p.user_id = :userId OR p.guardian_user_id = :userId)
            """, nativeQuery = true)
    int deleteNeedLabelsOfAccount(@Param("userId") UUID userId);
}
