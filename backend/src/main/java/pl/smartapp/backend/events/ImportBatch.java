package pl.smartapp.backend.events;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Paczka wydarzeń jednego źródła: body POST /api/admin/events/import i plik data/events_*.json
 * (ten sam kształt, więc import i seed idą tą samą ścieżką - EventImportService).
 *
 * <pre>{ "source": "gak", "fetchedAt": "...+01:00", "range": { "from": "2026-12-01", "to": "2026-12-08" }, "events": [...] }</pre>
 *
 * Wydarzenia zostają surowymi węzłami JSON - każde jest parsowane i walidowane osobno (EventIngestService),
 * więc jedno złe wydarzenie nie odrzuca całej paczki. Pola nieznane (np. "meta" ze scrapera) są ignorowane.
 *
 * @param from pierwszy dzień zakresu (data lokalna Europe/Warsaw)
 * @param to   ostatni dzień zakresu, włącznie
 */
public record ImportBatch(String source, OffsetDateTime fetchedAt, LocalDate from, LocalDate to,
                          List<JsonNode> events) {

    /** Taki sam prefiks jak w id wydarzenia ("gak" w "gak-1234"); limit = kolumna source_key varchar(50). */
    private static final Pattern SOURCE_PATTERN = Pattern.compile("[a-z0-9]{1,50}");

    /** Błędy w samej paczce (nie w pojedynczym wydarzeniu) - import odpowiada wtedy 400. */
    public static class InvalidBatchException extends RuntimeException {

        private final List<String> errors;

        InvalidBatchException(List<String> errors) {
            super(String.join("; ", errors));
            this.errors = List.copyOf(errors);
        }

        public List<String> errors() {
            return errors;
        }
    }

    /** Sprawdza kształt paczki. Wydarzeń w środku nie waliduje - to robi import, wydarzenie po wydarzeniu. */
    public static ImportBatch parse(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new InvalidBatchException(List.of("body: oczekiwano obiektu { source, fetchedAt, range, events }"));
        }
        List<String> errors = new ArrayList<>();

        String source = text(root, "source");
        if (source == null) {
            errors.add("source: wymagane");
        } else if (!SOURCE_PATTERN.matcher(source).matches()) {
            errors.add("source: tylko małe litery i cyfry (prefiks id wydarzeń, np. gak)");
        }

        OffsetDateTime fetchedAt = null;
        String fetchedAtText = text(root, "fetchedAt");
        if (fetchedAtText == null) {
            errors.add("fetchedAt: wymagane");
        } else {
            try {
                fetchedAt = OffsetDateTime.parse(fetchedAtText);
            } catch (DateTimeParseException e) {
                errors.add("fetchedAt: oczekiwano ISO 8601 z offsetem, np. 2026-12-01T12:00:00+01:00");
            }
        }

        LocalDate from = null;
        LocalDate to = null;
        JsonNode range = root.get("range");
        if (range == null || !range.isObject()) {
            errors.add("range: wymagany obiekt { from, to }");
        } else {
            from = date(range, "from", errors);
            to = date(range, "to", errors);
            if (from != null && to != null && to.isBefore(from)) {
                errors.add("range: to nie może być wcześniej niż from");
            }
        }

        JsonNode eventsNode = root.get("events");
        List<JsonNode> events = new ArrayList<>();
        if (eventsNode == null || !eventsNode.isArray()) {
            errors.add("events: wymagana tablica (może być pusta)");
        } else {
            eventsNode.forEach(events::add);
        }

        if (!errors.isEmpty()) {
            throw new InvalidBatchException(errors);
        }
        return new ImportBatch(source, fetchedAt, from, to, List.copyOf(events));
    }

    private static LocalDate date(JsonNode range, String field, List<String> errors) {
        String value = text(range, field);
        if (value == null) {
            errors.add("range." + field + ": wymagane (RRRR-MM-DD)");
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            errors.add("range." + field + ": oczekiwano daty RRRR-MM-DD");
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() && !value.asString().isBlank() ? value.asString() : null;
    }
}
