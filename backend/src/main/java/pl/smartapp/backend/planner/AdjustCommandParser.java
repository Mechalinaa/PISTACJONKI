package pl.smartapp.backend.planner;

import pl.smartapp.backend.districts.SearchText;
import pl.smartapp.backend.planner.DayPlan.ScheduledEvent;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Krótkie polecenie po polsku -> zmienione żądanie planu. Deterministyczne reguły, bez modelu językowego.
 * Wejście: znormalizowane żądanie (pole "request" z odpowiedzi) i aktualny plan (kontekst: odległości, ceny, tytuły).
 *
 * Nieznane polecenie = 400 z listą obsługiwanych (properties.supportedCommands).
 */
public final class AdjustCommandParser {

    public static final List<String> SUPPORTED = List.of(
            "bliżej (coś bliżej)", "bez wieczoru", "krócej (mniej)", "taniej", "za darmo", "pod dachem",
            "później", "od <godzina>, np. od 17 albo od 17:30", "bez <fragment tytułu>", "zamień <id wydarzenia>");

    static final double MIN_DISTANCE_KM = 1.0;
    static final LocalTime EVENING = LocalTime.of(18, 0);
    static final int LATER_MIN = 60;
    static final int SHORTEN_MIN = 120;
    static final int MIN_WINDOW_MIN = 30;

    private static final Set<String> CLOSER = Set.of("blizej", "cos blizej", "blisko", "closer", "nearer");
    private static final Set<String> NO_EVENING = Set.of("bez wieczoru", "bez wieczora", "nie wieczorem", "no evening");
    private static final Set<String> SHORTER = Set.of("krocej", "mniej", "krotszy", "krotszy plan", "shorter", "less");
    private static final Set<String> CHEAPER = Set.of("taniej", "cos taniej", "cheaper");
    private static final Set<String> FREE = Set.of("za darmo", "darmowe", "bezplatnie", "bezplatne", "bez pieniedzy",
            "0 zl", "free");
    private static final Set<String> INDOOR = Set.of("pod dachem", "w srodku", "pada", "deszcz", "jak pada", "indoor", "indoors");
    private static final Set<String> LATER = Set.of("pozniej", "pozniej zacznij", "later");
    private static final Set<String> STOP_WORDS = Set.of("tego", "tej", "ten", "te", "to", "ta", "tych", "the", "that", "this");
    private static final Pattern FROM_HOUR = Pattern.compile("(?:od|po|from)(?: godziny)? (\\d{1,2})(?: (\\d{2}))?");
    private static final Pattern EXCLUDE = Pattern.compile("(?:bez|without) (.+)");
    private static final Pattern REPLACE = Pattern.compile("(?:zamien|zamiana|wymien|replace|swap) (.+)");

    private final ZoneId zone;

    public AdjustCommandParser(ZoneId zone) {
        this.zone = zone;
    }

    /** @param request znormalizowane żądanie (from/to i maxEvents wypełnione) */
    public PlanRequest apply(PlanRequest request, String command, DayPlan current) {
        String raw = command == null ? "" : command.trim();
        String key = SearchText.normalize(raw);
        ZonedDateTime from = request.from().atZoneSameInstant(zone);
        ZonedDateTime to = request.to().atZoneSameInstant(zone);

        if (CLOSER.contains(key)) {
            return closer(request, current);
        }
        if (NO_EVENING.contains(key)) {
            ZonedDateTime evening = from.toLocalDate().atTime(EVENING).atZone(zone);
            if (!from.plusMinutes(MIN_WINDOW_MIN).isBefore(evening)) {
                throw invalid("Plan zaczyna się wieczorem – „bez wieczoru” nic tu nie zmieni. Spróbuj „od <godzina>”.");
            }
            return request.withTo((to.isBefore(evening) ? to : evening).toOffsetDateTime());
        }
        if (SHORTER.contains(key)) {
            return shorter(request, current, from, to);
        }
        if (CHEAPER.contains(key)) {
            BigDecimal base = request.budget() != null ? request.budget() : current.totalCost();
            return request.withBudget(base.divide(BigDecimal.TWO, 0, RoundingMode.FLOOR));
        }
        if (FREE.contains(key)) {
            return request.withBudget(BigDecimal.ZERO);
        }
        if (INDOOR.contains(key)) {
            return request.withIndoorOnly(true);
        }
        if (LATER.contains(key)) {
            return withFrom(request, from.plusMinutes(LATER_MIN), to);
        }
        Matcher hour = FROM_HOUR.matcher(key);
        if (hour.matches()) {
            int h = Integer.parseInt(hour.group(1));
            int m = hour.group(2) == null ? 0 : Integer.parseInt(hour.group(2));
            if (h > 23 || m > 59) {
                throw invalid("Godzina w „od <godzina>” musi być w zakresie 0–23, np. od 17 albo od 17:30.");
            }
            return withFrom(request, from.toLocalDate().atTime(h, m).atZone(zone), to);
        }
        Matcher replace = REPLACE.matcher(key);
        if (replace.matches()) {
            return exclude(request, current, replace.group(1), rawArgument(raw), true);
        }
        Matcher exclude = EXCLUDE.matcher(key);
        if (exclude.matches()) {
            return exclude(request, current, exclude.group(1), rawArgument(raw), false);
        }
        throw new PlanValidationException("UNKNOWN_COMMAND",
                "Nie znam polecenia „" + raw + "”. Obsługiwane: " + String.join(", ", SUPPORTED) + ".",
                Map.of("supportedCommands", SUPPORTED));
    }

    // ---------------------------------------------------------------- polecenia

    /** maxDistanceKm x 0,5 (min. 1 km). Bazą jest mniejsza z: obecny limit, najdalsze wydarzenie w planie. */
    private static PlanRequest closer(PlanRequest request, DayPlan current) {
        if (request.start() == null) {
            throw invalid("Bez punktu startu nie wiem, co jest bliżej – podaj start (dzielnicę albo lat/lng).");
        }
        double base = request.maxDistanceKm() == null ? PlanRequestNormalizer.DEFAULT_MAX_DISTANCE_KM : request.maxDistanceKm();
        double farthest = current.scheduled().stream().map(ScheduledEvent::distanceKm).filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue).max().orElse(base);
        double reduced = Math.round(Math.min(base, farthest) * 0.5 * 10) / 10.0;
        return request.withMaxDistanceKm(Math.max(MIN_DISTANCE_KM, reduced));
    }

    /** Mniej punktów (o jeden mniej niż teraz); przy jednym punkcie - okno krótsze o 2 h. */
    private static PlanRequest shorter(PlanRequest request, DayPlan current, ZonedDateTime from, ZonedDateTime to) {
        int events = current.scheduled().size();
        if (events >= 2) {
            return request.withMaxEvents(events - 1);
        }
        long window = Duration.between(from, to).toMinutes();
        if (window - SHORTEN_MIN < 60) {
            throw invalid("Plan jest już krótki – nie da się go skrócić bardziej.");
        }
        return request.withTo(to.minusMinutes(SHORTEN_MIN).toOffsetDateTime());
    }

    private static PlanRequest withFrom(PlanRequest request, ZonedDateTime newFrom, ZonedDateTime to) {
        if (newFrom.plusMinutes(MIN_WINDOW_MIN).isAfter(to)) {
            throw invalid("Po przesunięciu początku na " + PlanTexts.hour(newFrom) + " nie zostaje czasu do "
                    + PlanTexts.hour(to) + ". Wybierz wcześniejszą godzinę.");
        }
        return request.withFrom(newFrom.toOffsetDateTime());
    }

    /**
     * "bez <fragment tytułu>": wydarzenia z planu, których tytuł zawiera fragment (albo id = fragment).
     * "zamień <id>": jak wyżej, a gdy w planie nie ma takiego wydarzenia - id trafia do wykluczeń wprost.
     */
    private static PlanRequest exclude(PlanRequest request, DayPlan current, String normalizedArg, String rawArg,
                                       boolean acceptRawId) {
        List<String> matched = current.scheduled().stream()
                .filter(e -> SearchText.normalize(e.eventId()).equals(normalizedArg) || titleMatches(e.title(), normalizedArg))
                .map(ScheduledEvent::eventId)
                .toList();
        if (matched.isEmpty() && acceptRawId && !rawArg.isBlank()) {
            matched = List.of(rawArg);
        }
        if (matched.isEmpty()) {
            throw new PlanValidationException("INVALID_COMMAND",
                    "W planie nie ma wydarzenia pasującego do „" + rawArg + "”. Podaj fragment tytułu albo id z planu.",
                    Map.of("planEventIds", current.scheduled().stream().map(ScheduledEvent::eventId).toList(),
                            "supportedCommands", SUPPORTED));
        }
        Set<String> ids = new LinkedHashSet<>(request.excludeEventIds() == null ? List.of() : request.excludeEventIds());
        ids.addAll(matched);
        return request.withExcludeEventIds(new ArrayList<>(ids));
    }

    /**
     * Fragment pasuje do tytułu, gdy każde jego słowo (poza "tego", "ten"...) jest początkiem któregoś słowa tytułu
     * po odcięciu końcówki - polska odmiana: "bez koncertu jazzowego" pasuje do "Koncert jazzowy".
     */
    static boolean titleMatches(String title, String normalizedFragment) {
        List<String> titleWords = List.of(SearchText.normalize(title).split(" "));
        List<String> stems = List.of(normalizedFragment.split(" ")).stream()
                .filter(word -> !word.isEmpty() && !STOP_WORDS.contains(word))
                .map(AdjustCommandParser::stem)
                .toList();
        return !stems.isEmpty() && stems.stream().allMatch(stem -> titleWords.stream().anyMatch(word -> word.startsWith(stem)));
    }

    /** Odcięcie typowej końcówki: "koncertu" -> "konce", "jazzowego" -> "jazzow", "kino" bez zmian. */
    static String stem(String word) {
        if (word.length() >= 7) {
            return word.substring(0, word.length() - 3);
        }
        if (word.length() >= 5) {
            return word.substring(0, Math.max(4, word.length() - 2));
        }
        return word;
    }

    /** Tekst po pierwszym słowie, bez zmian (id wydarzeń są wrażliwe na wielkość liter). */
    private static String rawArgument(String raw) {
        String[] parts = raw.split("\\s+", 2);
        return parts.length < 2 ? "" : parts[1].trim();
    }

    private static PlanValidationException invalid(String detail) {
        return new PlanValidationException("INVALID_COMMAND", detail, Map.of("supportedCommands", SUPPORTED));
    }
}
