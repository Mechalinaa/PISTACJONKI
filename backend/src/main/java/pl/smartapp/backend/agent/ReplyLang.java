package pl.smartapp.backend.agent;

import pl.smartapp.backend.districts.SearchText;

import java.util.Locale;
import java.util.Map;

/**
 * Język, w którym agent rozmawia z rozmówcą (parametr replyLang narzędzi agenta).
 * Decyduje WYŁĄCZNIE o naszych tekstach (etykiety, zdania-ramki, "brak danych", dni tygodnia).
 * Tytuły, opisy i nazwy miejsc ze źródeł zostają w oryginale.
 *
 * To NIE jest parametr lang (preferowane języki samych wydarzeń) - patrz docs/ELEVENLABS_AGENT.md.
 * Parsowanie jest celowo pobłażliwe: wartość wpisuje model językowy, więc przyjmujemy "uk", "ua", "ukrainian",
 * "ukraiński", "українська", "en-GB", "english"... Nieznana albo pusta wartość = polski (bez błędu).
 */
enum ReplyLang {
    PL("pl"), EN("en"), UK("uk");

    private final String code;

    ReplyLang(String code) {
        this.code = code;
    }

    String code() {
        return code;
    }

    private static final Map<String, ReplyLang> ALIASES = Map.ofEntries(
            Map.entry("pl", PL), Map.entry("pol", PL), Map.entry("polish", PL), Map.entry("polski", PL),
            Map.entry("polsku", PL), Map.entry("po polsku", PL), Map.entry("polski jezyk", PL),
            Map.entry("en", EN), Map.entry("eng", EN), Map.entry("english", EN), Map.entry("angielski", EN),
            Map.entry("angielsku", EN), Map.entry("po angielsku", EN), Map.entry("in english", EN),
            Map.entry("uk", UK), Map.entry("ua", UK), Map.entry("ukr", UK), Map.entry("ukrainian", UK),
            Map.entry("ukrainski", UK), Map.entry("ukrainsku", UK), Map.entry("po ukrainsku", UK),
            Map.entry("in ukrainian", UK));

    /** Cyrylicy SearchText nie obsługuje (zostawia tylko a-z0-9), więc te warianty porównujemy osobno. */
    private static final Map<String, ReplyLang> CYRILLIC = Map.ofEntries(
            Map.entry("українська", UK), Map.entry("український", UK), Map.entry("українською", UK),
            Map.entry("укр", UK), Map.entry("укр.", UK),
            Map.entry("англійська", EN), Map.entry("англійською", EN), Map.entry("англ", EN), Map.entry("англ.", EN),
            Map.entry("польська", PL), Map.entry("польською", PL));

    /** null, pusty, nieznany -> PL. "en-GB", "uk_UA" -> pierwsza część. */
    static ReplyLang parse(String value) {
        if (value == null || value.isBlank()) {
            return PL;
        }
        String lower = value.trim().toLowerCase(Locale.ROOT);
        ReplyLang cyrillic = CYRILLIC.get(lower);
        if (cyrillic != null) {
            return cyrillic;
        }
        String key = SearchText.normalize(lower);
        ReplyLang found = ALIASES.get(key);
        if (found != null) {
            return found;
        }
        int separator = key.indexOf(' '); // "en-GB" -> "en gb", "uk_UA" -> "uk ua"
        return separator > 0 ? ALIASES.getOrDefault(key.substring(0, separator), PL) : PL;
    }
}
