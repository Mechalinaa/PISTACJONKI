package pl.smartapp.backend.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.districts.SearchText;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Szuka duplikatów: tego samego wydarzenia opublikowanego kilka razy pod różnymi id.
 * Typowe przypadki z danych: GAK na swojej stronie i trojmiasto.pl (przedruk), albo trojmiasto.pl
 * z jednym ogłoszeniem pod dwoma numerami impNNN.
 *
 * Czysta logika bez bazy i Springa - dostaje listę wydarzeń, zwraca "id duplikatu -> id głównego".
 * Zapis wyniku (kolumna duplicate_of) robi wywołujący.
 *
 * Dwa wydarzenia to samo wydarzenie, gdy zgadzają się WSZYSTKIE trzy warunki:
 *  1. czas: identyczny start (oba z godziną) albo ten sam dzień startu i końca (oba bez godziny);
 *  2. tytuł: >= 80% słów krótszego tytułu występuje w dłuższym
 *     ("„Danka złodziejka świąt” | Teatr Barnaby" ~ "Spektakl "Danka złodziejka świąt", Teatr Barnaby");
 *  3. miejsce: wszystkie słowa krótszej nazwy miejsca są w dłuższej ("GAK Winda" ~ "GAK. Winda")
 *     albo tak samo z adresem ("Grunwaldzka 197" ~ "Grunwaldzka 195/197").
 *
 * Warunek miejsca jest celowo ostry: ten sam film o tej samej godzinie w "Helios Forum"
 * i "Helios Metropolia" to dwa różne wydarzenia. Wolimy przepuścić duplikat niż skleić dwa różne.
 *
 * Wydarzenie główne w grupie duplikatów: źródło wyżej na liście priorytetów (źródło pierwotne,
 * np. GAK, przed agregatorem) -> więcej wypełnionych pól -> mniejsze id (żeby wynik był stały).
 * Kolejność źródeł: app.events.source-priority.
 */
@Component
final class EventDeduplicator {

    /** Minimalny udział słów krótszego tytułu, które muszą wystąpić w dłuższym. */
    static final double TITLE_THRESHOLD = 0.8;

    /**
     * Dopiski w tytułach, które jedno źródło dodaje, a drugie pomija: trojmiasto.pl pisze
     * "Spotkanie autorskie z Moniką Milewską", biblioteka (WBP) "Spotkanie z Moniką Milewską wokół książki ...".
     * Bez tego krótki tytuł przegrywa przez jedno słowo-wypełniacz (3/4 < 80%). Czas i miejsce nadal muszą się zgadzać.
     */
    private static final Set<String> TITLE_NOISE = Set.of("autorskie", "autorskim", "autorem");

    /**
     * Słowa bez znaczenia przy porównaniu miejsc: miasto, skróty ulic, dopiski typu "wejście od".
     * "gak" - nazwy placówek GAK różnią się tylko dopiskiem ("GAK Winda" / "Winda"), a samo "GAK"
     * nie może sprawić, że "GAK Winda" i "GAK Plama" będą tym samym miejscem.
     */
    private static final Set<String> VENUE_NOISE = Set.of(
            "gdansk", "gdansku", "ul", "al", "aleja", "pl", "plac", "os", "lok", "wejscie", "od", "pietro", "w",
            "gak");

    private final ZoneId zone;
    private final List<String> sourcePriority;

    /**
     * @param sourcePriority klucze źródeł od najważniejszego (np. ["gak", "trojmiasto"]);
     *                       źródła spoza listy są za wszystkimi z listy.
     */
    EventDeduplicator(@Value("${app.time-zone}") ZoneId zone,
                      @Value("${app.events.source-priority}") List<String> sourcePriority) {
        this.zone = zone;
        this.sourcePriority = List.copyOf(sourcePriority);
    }

    /**
     * @return id duplikatu -> id wydarzenia głównego. Wydarzeń głównych i unikalnych nie ma w mapie.
     */
    Map<String, String> findDuplicates(Collection<Event> events) {
        // Porównujemy tylko wydarzenia z tego samego dnia startu - inne i tak nie spełnią warunku czasu.
        Map<LocalDate, List<Candidate>> byDay = events.stream()
                .map(this::candidate)
                .collect(Collectors.groupingBy(Candidate::startDay, LinkedHashMap::new, Collectors.toList()));

        Map<String, String> duplicates = new HashMap<>();
        for (List<Candidate> day : byDay.values()) {
            for (List<Candidate> group : groups(day)) {
                Candidate main = group.stream().min(mainFirst()).orElseThrow();
                group.stream()
                        .filter(c -> c != main)
                        .forEach(c -> duplicates.put(c.event().getId(), main.event().getId()));
            }
        }
        return duplicates;
    }

    /** Czy dwa wydarzenia to to samo wydarzenie (warunki z opisu klasy). */
    boolean sameEvent(Event a, Event b) {
        return sameEvent(candidate(a), candidate(b));
    }

    // ---- grupowanie ----

    /**
     * Grupy (>= 2 wydarzenia) połączone relacją sameEvent. Union-find: jeśli A~B i B~C, to A, B, C
     * są jedną grupą i wszystkie duplikaty wskazują na jedno wydarzenie główne (bez łańcuchów).
     */
    private List<List<Candidate>> groups(List<Candidate> day) {
        int[] parent = new int[day.size()];
        Arrays.setAll(parent, i -> i);
        for (int i = 0; i < day.size(); i++) {
            for (int j = i + 1; j < day.size(); j++) {
                if (sameEvent(day.get(i), day.get(j))) {
                    parent[root(parent, i)] = root(parent, j);
                }
            }
        }
        Map<Integer, List<Candidate>> byRoot = new LinkedHashMap<>();
        for (int i = 0; i < day.size(); i++) {
            byRoot.computeIfAbsent(root(parent, i), k -> new ArrayList<>()).add(day.get(i));
        }
        return byRoot.values().stream().filter(g -> g.size() > 1).toList();
    }

    private static int root(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private Comparator<Candidate> mainFirst() {
        return Comparator.<Candidate>comparingInt(c -> priorityOf(c.event().getSourceKey()))
                .thenComparing(Comparator.comparingInt((Candidate c) -> filledFields(c.event())).reversed())
                .thenComparing(c -> c.event().getId());
    }

    private int priorityOf(String sourceKey) {
        int index = sourcePriority.indexOf(sourceKey);
        return index >= 0 ? index : sourcePriority.size();
    }

    /** Ile pól opcjonalnych jest wypełnionych - przy remisie źródeł wygrywa pełniejszy rekord. */
    private static int filledFields(Event e) {
        Venue venue = e.getVenue();
        Price price = e.getPrice();
        return (int) Stream.of(
                        e.getDescription(), e.getEnd(), e.getIndoor(), e.getRegistrationRequired(),
                        e.getBookingUrl(), e.getImageUrl(), e.getOrganizer(), e.getAccessibility(),
                        venue == null ? null : venue.address(), venue == null ? null : venue.lat(),
                        price == null ? null : price.min(), price == null ? null : price.isFree())
                .filter(Objects::nonNull)
                .count();
    }

    // ---- porównanie pary ----

    private boolean sameEvent(Candidate a, Candidate b) {
        return sameTime(a, b) && sameTitle(a, b) && sameVenue(a, b);
    }

    private static boolean sameTime(Candidate a, Candidate b) {
        Event x = a.event();
        Event y = b.event();
        if (x.isTimeKnown() != y.isTimeKnown()) {
            // "11:00" i "godzina nieznana" - nie wiemy, czy to ten sam termin, nie łączymy.
            return false;
        }
        if (x.isTimeKnown()) {
            return x.getStart().equals(y.getStart());
        }
        // Bez godziny start ma 00:00, a koniec (np. wystawy) ma 23:59 - porównujemy same dni.
        return a.startDay().equals(b.startDay()) && Objects.equals(a.endDay(), b.endDay());
    }

    private static boolean sameTitle(Candidate a, Candidate b) {
        Set<String> smaller = a.title().size() <= b.title().size() ? a.title() : b.title();
        Set<String> larger = smaller == a.title() ? b.title() : a.title();
        if (smaller.size() < 2) {
            // Jednowyrazowy tytuł ("Koncert") zawiera się w zbyt wielu innych - wymagamy identycznego.
            return !smaller.isEmpty() && smaller.equals(larger);
        }
        return containment(smaller, larger) >= TITLE_THRESHOLD;
    }

    private static boolean sameVenue(Candidate a, Candidate b) {
        return containment(a.venueName(), b.venueName()) == 1.0
                || containment(a.venueAddress(), b.venueAddress()) == 1.0;
    }

    /** Jaka część słów mniejszego zbioru występuje w większym (0 dla pustego zbioru). */
    private static double containment(Set<String> a, Set<String> b) {
        Set<String> smaller = a.size() <= b.size() ? a : b;
        Set<String> larger = smaller == a ? b : a;
        if (smaller.isEmpty()) {
            return 0;
        }
        long common = smaller.stream().filter(larger::contains).count();
        return (double) common / smaller.size();
    }

    // ---- przygotowanie danych ----

    /** Wydarzenie z policzonymi raz słowami i dniami - porównań jest O(n^2) w obrębie dnia. */
    private record Candidate(Event event, LocalDate startDay, LocalDate endDay,
                             Set<String> title, Set<String> venueName, Set<String> venueAddress) {
    }

    private Candidate candidate(Event e) {
        Venue venue = e.getVenue();
        return new Candidate(e,
                localDay(e.getStart()),
                e.getEnd() == null ? null : localDay(e.getEnd()),
                words(e.getTitle(), TITLE_NOISE),
                words(venue == null ? null : venue.name(), VENUE_NOISE),
                words(venue == null ? null : venue.address(), VENUE_NOISE));
    }

    private LocalDate localDay(Instant instant) {
        return instant.atZone(zone).toLocalDate();
    }

    /**
     * Słowa po normalizacji (małe litery, bez polskich znaków i interpunkcji). Pomijamy słowa
     * jednoliterowe ("i", "z", "w"), ale nie liczby - "7" w adresie odróżnia Targ Sienny 7 od 17.
     */
    private static Set<String> words(String text, Set<String> noise) {
        String normalized = SearchText.normalize(text);
        if (normalized.isEmpty()) {
            return Set.of();
        }
        return Arrays.stream(normalized.split(" "))
                .filter(w -> w.length() > 1 || Character.isDigit(w.charAt(0)))
                .filter(w -> !noise.contains(w))
                .collect(Collectors.toUnmodifiableSet());
    }
}
