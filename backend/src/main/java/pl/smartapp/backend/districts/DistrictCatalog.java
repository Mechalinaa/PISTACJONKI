package pl.smartapp.backend.districts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Słownik miejsc startu z pliku districts/gdansk_districts.json (zasób w jarze, tylko do odczytu).
 *
 * Współrzędne pochodzą z OpenStreetMap (Nominatim) - pobrane jednorazowo, źródło i data są w pliku.
 * Niczego tu nie liczymy ani nie zgadujemy; jedyna "pochodna" to grupy aliasów ("Zaspa" = dwie dzielnice),
 * które dopisujemy do listy aliasów obu dzielnic, żeby frontend też je widział.
 */
@Component
public class DistrictCatalog {

    static final String RESOURCE = "districts/gdansk_districts.json";

    /** Dzielnica administracyjna albo węzeł komunikacyjny (dworzec, przystanek). */
    public record Place(String id, String name, List<String> aliases, double lat, double lng) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Group(String alias, List<String> districts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record FileContent(String source, String fetchedAt, List<Group> groups, List<Place> districts, List<Place> hubs) {
    }

    private final List<Place> districts;
    private final List<Place> hubs;
    private final List<Group> groups;
    private final String source;

    public DistrictCatalog() {
        this(readClasspath());
    }

    DistrictCatalog(FileContent content) {
        this.groups = List.copyOf(content.groups() == null ? List.of() : content.groups());
        this.hubs = List.copyOf(content.hubs() == null ? List.of() : content.hubs());
        this.districts = withGroupAliases(content.districts(), groups);
        this.source = content.source() + " (pobrano " + content.fetchedAt() + ")";
    }

    public List<Place> districts() {
        return districts;
    }

    public List<Place> hubs() {
        return hubs;
    }

    List<Group> groups() {
        return groups;
    }

    public String source() {
        return source;
    }

    private static List<Place> withGroupAliases(List<Place> districts, List<Group> groups) {
        Map<String, List<String>> extra = new LinkedHashMap<>();
        for (Group group : groups) {
            for (String id : group.districts()) {
                extra.computeIfAbsent(id, k -> new ArrayList<>()).add(group.alias());
            }
        }
        return districts.stream()
                .map(d -> {
                    List<String> aliases = new ArrayList<>(extra.getOrDefault(d.id(), List.of()));
                    aliases.addAll(d.aliases() == null ? List.of() : d.aliases());
                    return new Place(d.id(), d.name(), List.copyOf(aliases), d.lat(), d.lng());
                })
                .toList();
    }

    private static FileContent readClasspath() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            return JsonMapper.builder().build().readValue(in, FileContent.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Nie można wczytać " + RESOURCE, e);
        }
    }
}
