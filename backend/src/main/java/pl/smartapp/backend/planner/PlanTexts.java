package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.dto.EventDto.PriceDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Krótkie teksty plannera. Ta sama reguła co w AgentEventFormatter: null nigdy nie staje się "0 zł" ani "nie".
 */
final class PlanTexts {

    static final String NO_DATA = "brak danych";
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    static final Map<String, String> LANGUAGES = Map.of(
            "pl", "polski", "en", "angielski", "uk", "ukraiński", "de", "niemiecki", "ru", "rosyjski");

    private PlanTexts() {
    }

    /** isFree=true -> "bezpłatne"; kwoty -> "30 zł" / "30–45 zł" / "do 45 zł"; brak -> "brak danych o cenie". */
    static String price(PriceDto price) {
        if (price == null) {
            return "brak danych o cenie";
        }
        if (Boolean.TRUE.equals(price.isFree())) {
            return "bezpłatne";
        }
        BigDecimal min = price.min();
        BigDecimal max = price.max();
        if (min != null) {
            if (max != null && max.compareTo(min) > 0) {
                return amount(min) + "–" + amount(max) + " zł";
            }
            return amount(min) + " zł";
        }
        if (max != null) {
            return "do " + amount(max) + " zł";
        }
        return Boolean.FALSE.equals(price.isFree()) ? "płatne, brak danych o cenie" : "brak danych o cenie";
    }

    /** 30.00 -> "30", 12.50 -> "12,50". */
    static String amount(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            return stripped.toPlainString();
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** 0.84 -> "0,8"; polski przecinek. */
    static String km(double value) {
        return String.format(Locale.ROOT, "%.1f", value).replace('.', ',');
    }

    static String hour(ZonedDateTime time) {
        return HOUR.format(time);
    }

    static String language(String code) {
        return LANGUAGES.getOrDefault(code, code);
    }
}
