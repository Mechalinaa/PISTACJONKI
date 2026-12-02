package pl.smartapp.backend.agent;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Polecenie zmiany planu (command) w języku rozmówcy -> polskie polecenie dla AdjustCommandParser.
 *
 * Dlaczego tutaj, a nie w AdjustCommandParser: parser porównuje teksty po SearchText.normalize, które zostawia
 * tylko a-z0-9 - cyrylica znika w całości, więc ukraińskich synonimów nie dałoby się tam bezpiecznie dodać.
 * Angielskie polecenia (closer, no evening, shorter, cheaper, free, indoors, later, from 17, without X, swap X)
 * parser już rozumie - przepuszczamy je bez zmian. Polskie też. Nieznane -> bez zmian (parser odda 400 z listą).
 */
final class AgentCommands {

    /** Dokładne frazy (małe litery, pojedyncze spacje) -> polskie polecenie. */
    private static final Map<String, String> PHRASES = Map.ofEntries(
            Map.entry("ближче", "bliżej"), Map.entry("щось ближче", "bliżej"), Map.entry("ближче до мене", "bliżej"),
            Map.entry("без вечора", "bez wieczoru"), Map.entry("без вечору", "bez wieczoru"), Map.entry("не ввечері", "bez wieczoru"),
            Map.entry("коротше", "krócej"), Map.entry("менше", "krócej"), Map.entry("коротший план", "krócej"),
            Map.entry("дешевше", "taniej"), Map.entry("щось дешевше", "taniej"),
            Map.entry("безкоштовно", "za darmo"), Map.entry("безплатно", "za darmo"), Map.entry("безкоштовні", "za darmo"),
            Map.entry("під дахом", "pod dachem"), Map.entry("у приміщенні", "pod dachem"), Map.entry("в приміщенні", "pod dachem"),
            Map.entry("всередині", "pod dachem"), Map.entry("якщо дощ", "pod dachem"),
            Map.entry("пізніше", "później"), Map.entry("почати пізніше", "później"));

    private static final Pattern FROM_HOUR = Pattern.compile("(?:від|з|після|о)\\s+(\\d{1,2}(?:[:.]\\d{2})?)(?:\\s*(?:год|години|годин))?");
    private static final Pattern REPLACE = Pattern.compile("(?:заміни|замінити|заміна|поміняй|поміняти)\\s+(.+)");
    private static final Pattern WITHOUT = Pattern.compile("без\\s+(.+)");

    private AgentCommands() {
    }

    static String toPolish(String command) {
        if (command == null || command.isBlank()) {
            return command;
        }
        String trimmed = command.trim();
        String key = trimmed.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replace('\'', '’');
        String phrase = PHRASES.get(key);
        if (phrase != null) {
            return phrase;
        }
        // Polecenia z listy adjustments w odpowiedzi (EN/UK) - zawsze przyjmujemy z powrotem.
        Optional<AgentText> listed = Arrays.stream(AgentText.values())
                .filter(t -> t.name().startsWith("CMD_"))
                .filter(t -> t.get(ReplyLang.UK).equals(key))
                .findFirst();
        if (listed.isPresent()) {
            return listed.get().pl();
        }
        Matcher hour = FROM_HOUR.matcher(key);
        if (hour.matches()) {
            return "od " + hour.group(1).replace('.', ':');
        }
        Matcher replace = REPLACE.matcher(trimmed.toLowerCase(Locale.ROOT));
        if (replace.matches()) {
            return "zamień " + trimmed.substring(trimmed.length() - replace.group(1).length()); // id zachowuje wielkość liter
        }
        Matcher without = WITHOUT.matcher(trimmed.toLowerCase(Locale.ROOT));
        if (without.matches()) {
            return "bez " + trimmed.substring(trimmed.length() - without.group(1).length());
        }
        return trimmed;
    }
}
