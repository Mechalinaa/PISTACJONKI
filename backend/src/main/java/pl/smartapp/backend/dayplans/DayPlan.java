package pl.smartapp.backend.dayplans;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Zapisany plan dnia (zakładka „Zaplanuj”). DRAFT = propozycja do akceptacji, ACCEPTED = zaakceptowany
 * (najwyżej jeden na dzień – indeks w bazie). Godziny to czas lokalny Europe/Warsaw dla planDate.
 *
 * To NIE jest planner.DayPlan (wynik obliczenia w pamięci) – ta encja przechowuje gotowy harmonogram.
 */
@Entity
@Table(name = "day_plans")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DayPlan {

    public enum Status { DRAFT, ACCEPTED }

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Column(nullable = false)
    private LocalDate planDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalTime endTime;

    /** Suma znanych kosztów; null = żaden koszt nie jest znany. */
    private BigDecimal totalEstimatedCost;

    /** true = co najmniej jedno wydarzenie ma nieznaną cenę (suma jest dolnym oszacowaniem). */
    @Column(nullable = false)
    private boolean costIncomplete;

    private String summary;

    /** Parametry plannera w formacie nextParams narzędzia make_plan (JSON) – baza dla zmian planu poleceniem. */
    @JdbcTypeCode(SqlTypes.JSON)
    private String requestParams;

    @OneToMany(mappedBy = "dayPlan", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orderIndex ASC")
    private List<DayPlanItem> items = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    DayPlan(UUID userId, LocalDate planDate, LocalTime startTime, LocalTime endTime) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.planDate = planDate;
        this.status = Status.DRAFT;
        this.startTime = startTime;
        this.endTime = endTime;
    }

    /** Podmienia elementy (kolejność = kolejność listy) i przelicza koszt. */
    void replaceItems(List<DayPlanItem> newItems) {
        items.clear();
        int index = 0;
        for (DayPlanItem item : newItems) {
            item.attach(this, index++);
            items.add(item);
        }
        recalculateCost();
    }

    void recalculateCost() {
        BigDecimal total = null;
        boolean incomplete = false;
        for (DayPlanItem item : items) {
            if (item.getEstimatedCost() != null) {
                total = (total == null ? BigDecimal.ZERO : total).add(item.getEstimatedCost());
            } else if (item.getType() == DayPlanItem.Type.EVENT) {
                incomplete = true;
            }
        }
        this.totalEstimatedCost = total;
        this.costIncomplete = incomplete;
    }
}
