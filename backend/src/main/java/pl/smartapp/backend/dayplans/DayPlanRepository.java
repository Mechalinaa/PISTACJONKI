package pl.smartapp.backend.dayplans;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface DayPlanRepository extends JpaRepository<DayPlan, UUID> {

    /** Tylko własne plany – cudzy plan „nie istnieje” (404). */
    Optional<DayPlan> findByIdAndUserId(UUID id, UUID userId);

    List<DayPlan> findByUserIdAndPlanDateOrderByUpdatedAtDesc(UUID userId, LocalDate planDate);

    List<DayPlan> findByUserIdAndPlanDateAndStatus(UUID userId, LocalDate planDate, DayPlan.Status status);
}
