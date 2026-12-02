package pl.smartapp.backend.dayplans;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Punkt planu dnia. EVENT wskazuje istniejące wydarzenie (eventId, FK do events) – nie kopiujemy wydarzeń,
 * tylko tytuł/miejsce do wyświetlenia. MEAL / BREAK / FREE_TIME / OTHER nie mają wydarzenia.
 * null w estimatedCost / travelTimeMinutes = nieznane (niczego nie zgadujemy).
 */
@Entity
@Table(name = "day_plan_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DayPlanItem {

    public enum Type { EVENT, MEAL, BREAK, FREE_TIME, OTHER, TRANSIT }

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "day_plan_id", nullable = false)
    private DayPlan dayPlan;

    private String eventId;

    @Column(nullable = false)
    private String title;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalTime endTime;

    private String location;

    private String address;

    private BigDecimal estimatedCost;

    private Integer travelTimeMinutes;

    private String url;

    /** Trasa komunikacji (JSON TransitRoute) – tylko dla TRANSIT, inaczej null. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    private String route;

    @Column(nullable = false)
    private int orderIndex;

    DayPlanItem(ScheduleItem item) {
        this.id = UUID.randomUUID();
        this.eventId = item.eventId();
        this.title = item.title();
        this.description = item.description();
        this.type = item.type();
        this.startTime = item.startTime();
        this.endTime = item.endTime();
        this.location = item.location();
        this.address = item.address();
        this.estimatedCost = item.estimatedCost();
        this.travelTimeMinutes = item.travelTimeMinutes();
        this.url = item.url();
        this.route = item.route();
    }

    void attach(DayPlan plan, int index) {
        this.dayPlan = plan;
        this.orderIndex = index;
    }
}
