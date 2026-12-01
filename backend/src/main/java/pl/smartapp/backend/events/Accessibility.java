package pl.smartapp.backend.events;

/**
 * Dostępność - przechowywana jako JSONB (nie filtrujemy po niej, więc nie potrzebujemy kolumn).
 * Hibernate 7 serializuje ten record do JSON-a przez Jackson 3 (Jackson3JsonFormatMapper),
 * wystarczy adnotacja {@code @JdbcTypeCode(SqlTypes.JSON)} na polu encji.
 *
 * signLanguage i raw doszły w EVENT_SCHEMA v2. Nowe pole w JSONB nie wymaga migracji:
 * starsze wiersze nie mają tych kluczy, więc wczytują się jako null ("nie wiadomo").
 */
public record Accessibility(
        Boolean wheelchair,
        Boolean elevator,
        Boolean accessibleToilet,
        Boolean inductionLoop,
        Boolean stepFree,
        Boolean signLanguage,
        String raw
) {
}
