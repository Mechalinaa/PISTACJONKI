package pl.smartapp.backend.labels.dto;

import java.util.Map;

/**
 * Etykieta w odpowiedzi GET /api/labels. "name" jest w języku z parametru ?lang=.
 * eventMapping i matchable są dla silnika rekomendacji; frontend używa code + name + type.
 */
public record LabelDto(
        String code,
        String type,
        String name,
        boolean matchable,
        Map<String, Object> eventMapping,
        String mappingNote
) {
}
