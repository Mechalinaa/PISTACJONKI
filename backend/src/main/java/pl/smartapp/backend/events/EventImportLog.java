package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;

/** Jeden wpis dziennika importów (tabela event_imports, migracja V5). Tylko liczby, bez treści wydarzeń. */
@Entity
@Table(name = "event_imports")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class EventImportLog {

    /** Skąd przyszła paczka. */
    enum Origin { API, SEED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String sourceKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Origin origin;

    @Column(nullable = false)
    private Instant fetchedAt;

    @Column(nullable = false)
    private LocalDate rangeFrom;

    @Column(nullable = false)
    private LocalDate rangeTo;

    private int received;
    private int inserted;
    private int updated;
    private int removed;
    private int rejected;

    @Column(nullable = false)
    private Instant importedAt;

    EventImportLog(ImportBatch batch, Origin origin, int inserted, int updated, int removed, int rejected,
                   Instant importedAt) {
        this.sourceKey = batch.source();
        this.origin = origin;
        this.fetchedAt = batch.fetchedAt().toInstant();
        this.rangeFrom = batch.from();
        this.rangeTo = batch.to();
        this.received = batch.events().size();
        this.inserted = inserted;
        this.updated = updated;
        this.removed = removed;
        this.rejected = rejected;
        this.importedAt = importedAt;
    }
}
