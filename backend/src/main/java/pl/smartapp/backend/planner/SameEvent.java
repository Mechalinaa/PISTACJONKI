package pl.smartapp.backend.planner;

import pl.smartapp.backend.districts.SearchText;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "To samo wydarzenie" z punktu widzenia osoby, która układa plan: ten sam tytuł (po normalizacji) niezależnie od
 * źródła, miejsca i godziny. Baza ukrywa już duplikaty (EventDeduplicator: ta sama godzina, tytuł i miejsce), ale
 * w planie i planie B nie chcemy też tego samego filmu w dwóch kinach ani tej samej wystawy z dwóch ogłoszeń
 * (np. Trojmiasto.pl publikuje wystawę dwa razy z różnym zakresem dat).
 *
 * Reguła tytułu jak w EventDeduplicator: >= 80% słów krótszego tytułu występuje w dłuższym; tytuł jednowyrazowy
 * musi być identyczny. Różnice:
 *  - słowa porównujemy po rdzeniu (pierwsze 4 znaki): ogłoszenia odmieniają nazwiska i nazwy
 *    ("Daria Ziółkowska / Słomiany korowód..." i "Wystawa Darii Ziółkowskiej | Słomiany korowód..."),
 *  - liczymy wszystkie słowa, także jednoliterowe ("Sala A" i "Sala B" to dwa różne wydarzenia).
 */
final class SameEvent {

    static final double TITLE_THRESHOLD = 0.8;
    static final int STEM = 4;

    private SameEvent() {
    }

    static Set<String> titleWords(String title) {
        String normalized = SearchText.normalize(title);
        if (normalized.isEmpty()) {
            return Set.of();
        }
        return Arrays.stream(normalized.split(" "))
                .map(w -> w.length() > STEM ? w.substring(0, STEM) : w)
                .collect(Collectors.toUnmodifiableSet());
    }

    static boolean similarTitles(Set<String> a, Set<String> b) {
        Set<String> smaller = a.size() <= b.size() ? a : b;
        Set<String> larger = smaller == a ? b : a;
        if (smaller.isEmpty()) {
            return false;
        }
        if (smaller.size() < 2) {
            return smaller.equals(larger);
        }
        long common = smaller.stream().filter(larger::contains).count();
        return (double) common / smaller.size() >= TITLE_THRESHOLD;
    }
}
