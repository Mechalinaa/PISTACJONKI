package pl.smartapp.backend.labels;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.labels.dto.LabelDto;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Publiczne API modułu labels dla innych modułów (profiles, groups): słownik, walidacja kodów, typy.
 *
 * Słownik ma kilkadziesiąt wierszy i zmienia się tylko migracjami, ale nie cache'ujemy go w pamięci:
 * testy i ewentualne migracje "na żywo" widzą wtedy zawsze aktualny stan, a zapytanie jest tanie.
 */
@Service
@Transactional(readOnly = true)
public class LabelService {

    /** Kolejność w odpowiedziach: najpierw według sort_order (który i tak grupuje typy). */
    public static final Comparator<Label> ORDER = Comparator.comparingInt(Label::getSortOrder).thenComparing(Label::getCode);

    private final LabelRepository repository;

    LabelService(LabelRepository repository) {
        this.repository = repository;
    }

    public List<LabelDto> list(LabelLanguage language) {
        return repository.findAllByOrderBySortOrderAsc().stream()
                .map(label -> toDto(label, language))
                .toList();
    }

    /** Słownik jako mapa kod -> etykieta, w kolejności sort_order. */
    public Map<String, Label> dictionary() {
        return repository.findAllByOrderBySortOrderAsc().stream()
                .collect(Collectors.toMap(Label::getCode, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    /**
     * Sprawdza kody z żądania. Nieznane kody -> 400 z pełną listą błędnych kodów (frontend podświetli wszystkie naraz).
     * Zwraca etykiety (bez duplikatów).
     */
    public List<Label> requireKnown(Collection<String> codes) {
        Map<String, Label> dictionary = dictionary();
        Set<String> unknown = new TreeSet<>();
        Map<String, Label> result = new LinkedHashMap<>();
        for (String code : codes) {
            Label label = code == null ? null : dictionary.get(code);
            if (label == null) {
                unknown.add(String.valueOf(code));
            } else {
                result.put(code, label);
            }
        }
        if (!unknown.isEmpty()) {
            throw ApiException.of(BAD_REQUEST, "UNKNOWN_LABELS",
                    "Nieznane kody etykiet: " + String.join(", ", unknown),
                    Map.of("invalidLabels", List.copyOf(unknown)));
        }
        return List.copyOf(result.values());
    }

    public static LabelDto toDto(Label label, LabelLanguage language) {
        return new LabelDto(label.getCode(), label.getType().name(), label.name(language),
                label.isMatchable(), label.getEventMapping(), label.getMappingNote());
    }
}
