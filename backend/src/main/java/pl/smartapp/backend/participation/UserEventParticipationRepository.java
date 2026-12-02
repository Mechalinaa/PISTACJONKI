package pl.smartapp.backend.participation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

interface UserEventParticipationRepository extends JpaRepository<UserEventParticipation, UUID> {

    boolean existsByUserIdAndEventId(UUID userId, String eventId);

    @Query("select p.eventId from UserEventParticipation p where p.userId = :userId")
    List<String> findEventIdsByUserId(@Param("userId") UUID userId);

    /**
     * Wstawienie odporne na równoległe kliknięcia (przycisk + agent naraz): duplikat pary jest pomijany przez bazę.
     *
     * @return 1 = dodano, 0 = już było
     */
    @Modifying
    @Query(value = """
            INSERT INTO user_event_participations (id, user_id, event_id, created_at)
            VALUES (:id, :userId, :eventId, now())
            ON CONFLICT (user_id, event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("userId") UUID userId, @Param("eventId") String eventId);

    @Modifying
    @Query("delete from UserEventParticipation p where p.userId = :userId and p.eventId = :eventId")
    int deleteByUserIdAndEventId(@Param("userId") UUID userId, @Param("eventId") String eventId);
}
