package pl.smartapp.backend.planner;

import pl.smartapp.backend.districts.SearchText;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Szczególne potrzeby z żądania planu i pola EVENT_SCHEMA.md, które je potwierdzają.
 *
 * Reguła dla pola dostępności (accessibility.*):
 *  - false w danych = wykluczenie (źródło mówi wprost, że się nie da),
 *  - null = dopuszczone z niższą oceną i ostrzeżeniem "brak danych w źródle",
 *  - true = wyższa ocena.
 * family nie ma pola dostępności - sprawdzamy audience (EventScorer). slowWalk wpływa tylko na tempo marszu i bufor.
 * stroller sprawdza stepFree: schody wykluczają wózek, ale "dostęp dla wózków inwalidzkich" nie jest dowodem dla wózka dziecięcego.
 */
public enum Need {
    WHEELCHAIR("wheelchair", "dostęp dla wózków", AccessibilityDto::wheelchair, true, true,
            "wozek inwalidzki", "na wozku", "niepelnosprawnosc ruchowa"),
    STEP_FREE("stepFree", "bez schodów", AccessibilityDto::stepFree, false, false,
            "step free", "bez schodow", "schody"),
    INDUCTION_LOOP("inductionLoop", "pętla indukcyjna", AccessibilityDto::inductionLoop, false, false,
            "petla indukcyjna", "petla", "aparat sluchowy"),
    FAMILY("family", "dla dzieci/rodzin", null, true, false,
            "dzieci", "rodzina", "z dziecmi", "kids", "children"),
    STROLLER("stroller", "bez schodów (wózek dziecięcy)", AccessibilityDto::stepFree, true, true,
            "wozek dzieciecy", "wozek", "wozkiem"),
    SLOW_WALK("slowWalk", "wolniejsze tempo", null, true, true,
            "laska", "o lasce", "cane", "wolno", "wolne tempo"),
    TOILET("toilet", "toaleta dostępna", AccessibilityDto::accessibleToilet, false, false,
            "toaleta", "wc", "accessible toilet"),
    /** Polski język migowy: accessibility.signLanguage, a bez niego grupa "gluchi" (EventScorer.needValue). */
    SIGN_LANGUAGE("signLanguage", "tłumaczenie PJM", AccessibilityDto::signLanguage, false, false,
            "pjm", "jezyk migowy", "polski jezyk migowy", "sign language", "migowy");

    private final String code;
    private final String label;
    private final Function<AccessibilityDto, Boolean> field;
    private final boolean slowWalking;
    private final boolean longerBuffer;
    private final List<String> aliases;

    Need(String code, String label, Function<AccessibilityDto, Boolean> field, boolean slowWalking,
         boolean longerBuffer, String... aliases) {
        this.code = code;
        this.label = label;
        this.field = field;
        this.slowWalking = slowWalking;
        this.longerBuffer = longerBuffer;
        this.aliases = List.of(aliases);
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** Wolniejszy marsz (3 km/h zamiast 4,5): laska, wózek, małe dzieci. */
    public boolean slowWalking() {
        return slowWalking;
    }

    /** Bufor 15 min zamiast 10 między punktami: wózek albo laska. */
    public boolean longerBuffer() {
        return longerBuffer;
    }

    /** false = ta potrzeba nie ma pola dostępności (family, slowWalk). */
    public boolean hasAccessibilityField() {
        return field != null;
    }

    /** Wartość z danych wydarzenia: true/false/null (null także, gdy brak całego obiektu accessibility). */
    public Boolean valueIn(AccessibilityDto accessibility) {
        if (field == null || accessibility == null) {
            return null;
        }
        return field.apply(accessibility);
    }

    /** Kod z kontraktu (wheelchair) albo prosty polski/angielski alias (laska, wózek dziecięcy). */
    public static Optional<Need> parse(String value) {
        String key = SearchText.normalize(value);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(need -> SearchText.normalize(need.code).replace(" ", "").equals(key.replace(" ", ""))
                        || need.aliases.stream().anyMatch(alias -> SearchText.normalize(alias).equals(key)))
                .findFirst();
    }

    public static List<String> codes() {
        return Arrays.stream(values()).map(Need::code).toList();
    }
}
