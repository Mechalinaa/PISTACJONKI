package pl.smartapp.backend.labels;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;

/**
 * Etykieta ze słownika. Słownik jest tylko do odczytu z poziomu aplikacji ({@link Immutable}) -
 * zmieniamy go wyłącznie migracjami Flyway, bo kody etykiet są zapisane w profilach.
 */
@Entity
@Table(name = "label")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Label {

    @Id
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LabelType type;

    @Column(nullable = false)
    private String namePl;

    @Column(nullable = false)
    private String nameEn;

    @Column(nullable = false)
    private String nameUk;

    /** JSONB - przekazywany dalej 1:1 (silnik rekomendacji interpretuje go według docs/PROFILES_API.md). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> eventMapping;

    @Column(nullable = false)
    private boolean matchable;

    private String mappingNote;

    @Column(nullable = false)
    private int sortOrder;

    public String name(LabelLanguage language) {
        return switch (language) {
            case PL -> namePl;
            case EN -> nameEn;
            case UK -> nameUk;
        };
    }
}
