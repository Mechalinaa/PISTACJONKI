package pl.smartapp.backend.districts;

import org.springframework.stereotype.Service;
import pl.smartapp.backend.districts.DistrictCatalog.Place;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Zamienia to, co powiedział człowiek ("zaspa", "Orunia", "Starówka", "dworzec"), na punkt startu.
 *
 * Kolejność dopasowania:
 *  1. dokładny klucz po normalizacji (nazwa, alias, grupa aliasów, węzeł komunikacyjny);
 *  2. to samo po odcięciu przedrostka "Gdańsk" ("Gdańsk Oliwa" -> "Oliwa").
 * Nic więcej nie zgadujemy - przy braku dopasowania zwracamy podpowiedzi (literówki, odmiana:
 * "Zaspie", "Oruni"), a decyzję zostawiamy rozmówcy. Agent pyta "czy chodziło o ...?".
 *
 * Grupa ("Zaspa" = Zaspa-Młyniec + Zaspa-Rozstaje) daje punkt pośrodku środków jej dzielnic -
 * to średnia dwóch prawdziwych punktów z OSM, a nie wymyślona współrzędna.
 */
@Service
public class DistrictResolver {

    private static final int MAX_SUGGESTIONS = 3;
    private static final String CITY_PREFIX = "gdansk ";

    public sealed interface Resolution permits Match, NoMatch {
    }

    /** label = to, co agent może powtórzyć ("Zaspa", "Piecki-Migowo"); places = dzielnice/węzły, które obejmuje. */
    public record Match(String label, List<Place> places, double lat, double lng) implements Resolution {
    }

    public record NoMatch(String query, List<String> suggestions) implements Resolution {
    }

    private record Target(String label, List<Place> places) {
    }

    private final Map<String, Target> index = new LinkedHashMap<>();

    public DistrictResolver(DistrictCatalog catalog) {
        Map<String, Place> byId = new LinkedHashMap<>();
        catalog.districts().forEach(d -> byId.put(d.id(), d));

        // Grupy najpierw: "Zaspa" ma wskazywać obie dzielnice, a nie pierwszą, która ma ten alias.
        for (DistrictCatalog.Group group : catalog.groups()) {
            List<Place> places = group.districts().stream().map(byId::get).toList();
            put(group.alias(), new Target(group.alias(), places));
        }
        for (Place district : catalog.districts()) {
            Target target = new Target(district.name(), List.of(district));
            put(district.name(), target);
            put(district.id(), target);
            district.aliases().forEach(alias -> put(alias, target));
        }
        for (Place hub : catalog.hubs()) {
            Target target = new Target(hub.name(), List.of(hub));
            put(hub.name(), target);
            hub.aliases().forEach(alias -> put(alias, target));
        }
    }

    private void put(String key, Target target) {
        index.putIfAbsent(SearchText.normalize(key), target); // pierwszy wygrywa (grupy > dzielnice > węzły)
    }

    public Resolution resolve(String text) {
        String key = SearchText.normalize(text);
        if (key.isEmpty()) {
            return new NoMatch(text, List.of());
        }
        Target target = index.get(key);
        if (target == null && key.startsWith(CITY_PREFIX)) {
            target = index.get(key.substring(CITY_PREFIX.length()));
        }
        if (target != null) {
            return toMatch(target);
        }
        return new NoMatch(text, suggestions(key));
    }

    private static Match toMatch(Target target) {
        double lat = target.places().stream().mapToDouble(Place::lat).average().orElseThrow();
        double lng = target.places().stream().mapToDouble(Place::lng).average().orElseThrow();
        return new Match(target.label(), target.places(), lat, lng);
    }

    /**
     * Podpowiedzi: klucze z małą odległością edycyjną (literówki) albo ze wspólnym początkiem
     * (polska odmiana: "zaspie" ~ "zaspa", "wrzeszczu" ~ "wrzeszcz"). Najlepsze najpierw.
     */
    private List<String> suggestions(String key) {
        record Candidate(String label, int score) {
        }
        Set<String> labels = new LinkedHashSet<>();
        index.entrySet().stream()
                .map(entry -> new Candidate(entry.getValue().label(), score(key, entry.getKey())))
                .filter(candidate -> candidate.score() < Integer.MAX_VALUE)
                .sorted(Comparator.comparingInt(Candidate::score))
                .forEach(candidate -> labels.add(candidate.label()));
        return labels.stream().limit(MAX_SUGGESTIONS).toList();
    }

    /** Mniej = lepiej; MAX_VALUE = nie podpowiadamy. */
    private static int score(String input, String key) {
        int distance = SearchText.distance(input, key);
        if (distance <= Math.max(1, key.length() / 3)) {
            return distance;
        }
        int prefix = commonPrefix(input, key);
        if (prefix >= 4 && prefix >= Math.min(input.length(), key.length()) - 2) {
            return distance + 1;
        }
        return Integer.MAX_VALUE;
    }

    private static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }
}
