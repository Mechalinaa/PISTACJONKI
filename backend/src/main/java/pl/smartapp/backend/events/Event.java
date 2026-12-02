package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Encja wydarzenia - jeden wiersz tabeli events.
 *
 * Najważniejsze decyzje:
 *  - id jest naturalnym kluczem ze źródła ("gak-1234"), a nie generowaną liczbą,
 *    dzięki temu ponowny import tego samego wydarzenia aktualizuje rekord zamiast tworzyć duplikat;
 *  - daty to {@link Instant} (moment w czasie = timestamptz); strefę Europe/Warsaw dokładamy dopiero w API;
 *  - wszystkie pola "może nie być w źródle" są wrapperami (Boolean, Double, ...), nigdy prymitywami.
 */
@Entity
@Table(name = "events")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED) // JPA wymaga konstruktora bezargumentowego
public class Event {

    @Id
    private String id;

    @Column(nullable = false)
    private String sourceKey;

    @Column(nullable = false)
    private String title;

    private String description;

    @Column(nullable = false) // zapis przez EventCategoryConverter
    private EventCategory category;

    @JdbcTypeCode(SqlTypes.ARRAY) // PostgreSQL text[]
    @Column(nullable = false)
    private String[] tags;

    @Column(name = "start_at", nullable = false)
    private Instant start;

    @Column(name = "end_at")
    private Instant end;

    @Embedded
    private Venue venue;

    @Embedded
    private Price price;

    private Boolean indoor;

    @Embedded
    private Audience audience;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private String[] languages;

    @JdbcTypeCode(SqlTypes.JSON) // PostgreSQL jsonb <-> record Accessibility
    private Accessibility accessibility;

    private Boolean registrationRequired;

    @Embedded
    private EventSource source;

    @Column(nullable = false)
    private String url;

    @Column(nullable = false)
    private Instant fetchedAt;

    // ---- Pola z EVENT_SCHEMA.md v2/v3 (migracja V4) ----

    /**
     * Prymityw, a nie Boolean - to jedyne pole, które nie może być "nieznane":
     * false = źródło podaje tylko datę, a godzina w start (00:00) nie jest prawdziwą godziną rozpoczęcia.
     */
    @Column(nullable = false)
    private boolean timeKnown;

    private String seriesId;

    private String sourceCategory;

    private String organizer;

    private String imageUrl;

    private Boolean isOnline;

    private String bookingUrl;

    @JdbcTypeCode(SqlTypes.JSON) // jsonb <-> record RawText (oryginalny tekst daty/godziny ze źródła)
    private RawText raw;

    // ---- Godziny otwarcia wystawy (EVENT_SCHEMA.md v4, migracja V7) ----

    /** null = źródło nie podaje godzin otwarcia. Tylko przy timeKnown = false (wystawa trwająca wiele dni). */
    @JdbcTypeCode(SqlTypes.JSON)
    private OpeningHours openingHours;

    // ---- Duplikaty (migracja V6) ----

    /**
     * Id wydarzenia głównego, gdy to jest duplikat (to samo wydarzenie z innego ogłoszenia / źródła).
     * null = wydarzenie główne albo unikalne. Nie przychodzi ze scrapera - ustawia je
     * {@link EventDeduplicator} po imporcie, a wyszukiwanie pomija wiersze z wartością.
     */
    private String duplicateOf;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public Event(String id) {
        this.id = id;
    }
}
