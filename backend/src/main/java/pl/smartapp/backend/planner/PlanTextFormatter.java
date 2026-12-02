package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanItem.VenueInfo;
import pl.smartapp.backend.planner.PlanResponse.Alternative;
import pl.smartapp.backend.planner.PlanResponse.RainVariant;
import pl.smartapp.backend.planner.PlanResponse.Replacement;
import pl.smartapp.backend.planner.TravelEstimator.Mode;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Plan dnia jako zwykły tekst (POST /api/plans/text) - dla zwykłego telefonu, SMS-a i wydruku. Czysta logika.
 *
 * sms   - zwięźle (do ok. 600 znaków): data, punkty z godziną, miejscem i ceną, dojazdy, plan B, jeden link.
 *         Za długi plan przycinamy uczciwie: "+ N punktów, pełny plan w aplikacji".
 * print - pełna wersja do wydruku: adresy, linki do źródła i trasy, dostępność (tylko z danych), plan B, pogoda.
 *
 * Bez emoji i markdownu. Ta sama reguła co w całym plannerze: null nigdy nie staje się "0 zł" ani "nie" -
 * piszemy "brak danych". Godziny w strefie aplikacji (Europe/Warsaw).
 */
final class PlanTextFormatter {

    static final int SMS_LIMIT = 600;
    static final int SMS_TITLE_MAX = 60;
    static final String NO_ACCESSIBILITY = "brak danych o dostępności";

    private static final Locale PL = Locale.forLanguageTag("pl-PL");
    private static final DateTimeFormatter SMS_DATE = DateTimeFormatter.ofPattern("d.MM", PL);
    /** Skróty dni bez kropki (JDK daje "wt."), pn = poniedziałek. */
    private static final List<String> SMS_DAYS = List.of("pn", "wt", "śr", "czw", "pt", "sob", "nd");
    private static final DateTimeFormatter PRINT_DAY = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", PL);

    private final ZoneId zone;

    PlanTextFormatter(ZoneId zone) {
        this.zone = zone;
    }

    // ================================================================ SMS

    String sms(PlanResponse plan) {
        String header = "Gdańsk na dziś, " + smsDay(plan) + ":";
        List<EventItem> events = events(plan.items());
        if (events.isEmpty()) {
            return header + "\n" + plan.message();
        }

        // Blok = dojazd/przerwa przed wydarzeniem + samo wydarzenie; przycinamy całymi blokami od końca.
        List<String> blocks = new ArrayList<>();
        StringBuilder pending = new StringBuilder();
        for (PlanItem item : plan.items()) {
            switch (item) {
                case TravelItem t -> pending.append(smsTravel(t)).append('\n');
                case BreakItem b -> pending.append("(przerwa ").append(time(b.start())).append('–').append(time(b.end()))
                        .append(")\n");
                case EventItem e -> {
                    blocks.add(pending + smsEvent(e));
                    pending.setLength(0);
                }
            }
        }
        String planB = smsPlanB(plan);
        String link = "Szczegóły: " + events.getFirst().url();

        for (int shown = blocks.size(); shown >= 1; shown--) {
            int hidden = blocks.size() - shown;
            List<String> lines = new ArrayList<>();
            lines.add(header);
            lines.addAll(blocks.subList(0, shown));
            if (hidden > 0) {
                lines.add("+ " + hidden + " " + points(hidden) + ", pełny plan w aplikacji");
            }
            String withoutPlanB = join(lines, link);
            if (planB != null && hidden == 0) {
                String full = join(withLine(lines, planB), link);
                if (full.length() <= SMS_LIMIT) {
                    return full;
                }
            }
            // Plan B odpada przed punktami planu - punkty są ważniejsze.
            if (withoutPlanB.length() <= SMS_LIMIT || shown == 1) {
                return withoutPlanB;
            }
        }
        throw new IllegalStateException("nieosiągalne");
    }

    private String smsEvent(EventItem e) {
        StringBuilder line = new StringBuilder(timeRange(e)).append(' ').append(shorten(e.title(), SMS_TITLE_MAX));
        String place = place(e.venue());
        if (place != null) {
            line.append(" – ").append(place);
        }
        return line.append(" (").append(priceShort(e)).append(')').toString();
    }

    private static String smsTravel(TravelItem t) {
        return "→ " + (t.mode() == Mode.WALK ? "dojście" : "dojazd") + " ok. " + t.minutes() + " min "
                + t.mode().spoken() + " (szacunek)";
    }

    /** Wariant na deszcz (lista wydarzeń) albo pierwszy zamiennik; null = brak planu B. */
    private String smsPlanB(PlanResponse plan) {
        RainVariant rain = plan.planB() == null ? null : plan.planB().rainVariant();
        if (rain != null && !events(rain.items()).isEmpty()) {
            List<String> parts = events(rain.items()).stream()
                    .map(e -> time(e.start()) + " " + shorten(e.title(), 40)).toList();
            return "Plan B na deszcz: " + String.join("; ", parts)
                    + (rain.indoorConfirmed() ? "" : " (brak danych, czy pod dachem)");
        }
        if (plan.planB() == null) {
            return null;
        }
        for (Replacement replacement : replacements(plan)) {
            if (!replacement.alternatives().isEmpty()) {
                Alternative a = replacement.alternatives().getFirst();
                String instead = byId(plan).containsKey(replacement.forEventId())
                        ? " (zamiast " + time(byId(plan).get(replacement.forEventId()).start()) + ")" : "";
                return "Plan B" + instead + ": " + time(a.start()) + " " + shorten(a.title(), 50)
                        + (a.venueName() == null ? "" : " – " + a.venueName());
            }
        }
        return null;
    }

    private String smsDay(PlanResponse plan) {
        OffsetDateTime from = plan.request() == null ? null : plan.request().from();
        if (from == null) {
            List<EventItem> events = events(plan.items());
            if (events.isEmpty()) {
                return "plan dnia";
            }
            from = events.getFirst().start();
        }
        ZonedDateTime day = local(from);
        return SMS_DAYS.get(day.getDayOfWeek().getValue() - 1) + " " + SMS_DATE.format(day);
    }

    // ================================================================ PRINT

    /**
     * @param accessibility dostępność wydarzeń z bazy (eventId -> pole accessibility); brak wpisu albo null =
     *                      "brak danych o dostępności"
     */
    String print(PlanResponse plan, Map<String, AccessibilityDto> accessibility) {
        List<String> out = new ArrayList<>();
        out.add("GDAŃSK NA DZIŚ – PLAN DNIA");
        PlanRequest request = plan.request();
        if (request != null && request.from() != null && request.to() != null) {
            out.add(capitalize(PRINT_DAY.format(local(request.from()))) + ", " + time(request.from()) + "–" + time(request.to()));
        }
        if (request != null && request.start() != null && request.start().district() != null) {
            out.add("Start: " + request.start().district());
        }
        out.add("");
        out.add(plan.message());
        out.add("");
        out.add("Pogoda: " + (plan.weather() == null ? "brak prognozy" : plan.weather().summary()));
        if (events(plan.items()).isEmpty()) {
            return String.join("\n", out) + "\n";
        }
        out.add("");

        int number = 0;
        for (PlanItem item : plan.items()) {
            switch (item) {
                case EventItem e -> {
                    number++;
                    printEvent(out, number, e, accessibility.get(e.eventId()));
                }
                case TravelItem t -> {
                    out.add("   " + (t.mode() == Mode.WALK ? "Dojście" : "Dojazd") + ": ok. " + t.minutes() + " min "
                            + t.mode().spoken() + ", ok. " + PlanTexts.km(t.distanceKm()) + " km (szacunek)");
                    if (t.mapsUrl() != null) {
                        out.add("   Trasa: " + t.mapsUrl());
                    }
                    out.add("");
                }
                case BreakItem b -> {
                    out.add("   Przerwa " + time(b.start()) + "–" + time(b.end()) + " (" + b.minutes() + " min): " + b.reason());
                    out.add("");
                }
            }
        }

        printPlanB(out, plan);
        if (plan.note() != null) {
            out.add("Uwaga: " + plan.note());
        }
        return String.join("\n", out) + "\n";
    }

    private void printEvent(List<String> out, int number, EventItem e, AccessibilityDto accessibility) {
        out.add(number + ". " + timeRange(e) + "  " + e.title());
        if (e.openingHours() != null) {
            out.add("   (proponowana wizyta w godzinach otwarcia wg źródła – czas wizyty to szacunek)");
        } else if (e.flexible()) {
            out.add("   (proponowana wizyta – wydarzenie trwa dłużej, czas wizyty to szacunek)");
        } else if (e.endEstimated()) {
            out.add("   (źródło nie podaje godziny zakończenia – koniec to szacunek)");
        }
        String place = place(e.venue());
        out.add("   Miejsce: " + (place == null ? PlanTexts.NO_DATA : place));
        out.add("   Cena: " + priceShort(e));
        out.add("   Dostępność (wg źródła): " + accessibility(accessibility));
        if (Boolean.TRUE.equals(e.registrationRequired())) {
            out.add("   Zapisy: wymagane" + (e.bookingUrl() == null ? " – szczegóły na stronie wydarzenia" : " – " + e.bookingUrl()));
        } else if (e.bookingUrl() != null) {
            out.add("   Zapisy/bilety: " + e.bookingUrl());
        }
        if (e.why() != null && !e.why().isBlank()) {
            out.add("   Dlaczego: " + e.why());
        }
        for (String warning : e.warnings()) {
            out.add("   Uwaga: " + warning);
        }
        out.add("   Źródło: " + e.url());
        out.add("");
    }

    private void printPlanB(List<String> out, PlanResponse plan) {
        if (plan.planB() == null) {
            return;
        }
        RainVariant rain = plan.planB().rainVariant();
        List<Replacement> replacements = replacements(plan).stream()
                .filter(r -> !r.alternatives().isEmpty()).toList();
        if (rain == null && replacements.isEmpty()) {
            return;
        }
        out.add("PLAN B");
        if (rain != null) {
            out.add(rain.reason());
            for (EventItem e : events(rain.items())) {
                String place = place(e.venue());
                out.add(" - " + timeRange(e) + "  " + e.title() + (place == null ? "" : " – " + place)
                        + " (" + priceShort(e) + ")" + (rain.indoorConfirmed() ? "" : " – brak danych, czy pod dachem"));
                out.add("   Źródło: " + e.url());
            }
        }
        Map<String, EventItem> byId = byId(plan);
        for (Replacement replacement : replacements) {
            EventItem original = byId.get(replacement.forEventId());
            out.add("Zamiast: " + (original == null ? replacement.forEventId() : time(original.start()) + " " + original.title()));
            for (Alternative a : replacement.alternatives()) {
                out.add(" - " + time(a.start()) + "–" + (a.endEstimated() ? "ok. " : "") + time(a.end()) + "  " + a.title()
                        + (a.venueName() == null ? "" : " – " + a.venueName())
                        + " (" + (a.price() == null ? "cena: " + PlanTexts.NO_DATA : priceShort(a.price())) + ")");
                out.add("   Źródło: " + a.url());
            }
        }
        out.add("");
    }

    /**
     * Zamienniki bez duplikatów: to samo wydarzenie z innego źródła (ten sam tytuł i start co zastępowane)
     * nie jest planem B - pomijamy je w tekście.
     */
    private List<Replacement> replacements(PlanResponse plan) {
        Map<String, EventItem> byId = byId(plan);
        return plan.planB().replacements().stream().map(r -> {
            EventItem original = byId.get(r.forEventId());
            List<Alternative> alternatives = r.alternatives().stream()
                    .filter(a -> original == null || !(a.start().isEqual(original.start())
                            && letters(a.title()).equals(letters(original.title()))))
                    .toList();
            return new Replacement(r.forEventId(), alternatives);
        }).toList();
    }

    /** Tylko pola podane w źródle (tak/nie); gdy żadnego - "brak danych o dostępności". */
    static String accessibility(AccessibilityDto a) {
        if (a == null) {
            return NO_ACCESSIBILITY;
        }
        List<String> known = new ArrayList<>();
        add(known, "dostęp dla wózków", a.wheelchair());
        add(known, "winda", a.elevator());
        add(known, "bez schodów", a.stepFree());
        add(known, "toaleta dostępna", a.accessibleToilet());
        add(known, "pętla indukcyjna", a.inductionLoop());
        add(known, "tłumaczenie na PJM", a.signLanguage());
        String raw = a.raw() == null || a.raw().isBlank() ? null : "opis ze źródła: „" + a.raw().strip() + "”";
        if (known.isEmpty()) {
            return raw == null ? NO_ACCESSIBILITY : raw;
        }
        return String.join("; ", known) + "; pozostałe: brak danych" + (raw == null ? "" : "; " + raw);
    }

    private static void add(List<String> known, String label, Boolean value) {
        if (value != null) {
            known.add(label + ": " + (value ? "tak" : "nie"));
        }
    }

    // ================================================================ wspólne

    private String timeRange(EventItem e) {
        String end = (e.endEstimated() || e.flexible() ? "ok. " : "") + time(e.end());
        return time(e.start()) + "–" + end;
    }

    /** "bezpłatne" / "30 zł" / "cena: brak danych" / "płatne, cena: brak danych". */
    private static String priceShort(EventItem e) {
        return priceShort(e.price() == null ? null : e.price().text());
    }

    private static String priceShort(String text) {
        if (text == null || text.equals("brak danych o cenie")) {
            return "cena: " + PlanTexts.NO_DATA;
        }
        if (text.equals("płatne, brak danych o cenie")) {
            return "płatne, cena: " + PlanTexts.NO_DATA;
        }
        return text;
    }

    /** "Nazwa, adres" (adres pomijamy, gdy pusty albo zawarty już w nazwie); null = źródło nie podaje miejsca. */
    static String place(VenueInfo venue) {
        if (venue == null) {
            return null;
        }
        String name = blankToNull(venue.name());
        String address = blankToNull(venue.address());
        if (name == null) {
            return address;
        }
        if (address == null || letters(name).contains(letters(address))) {
            return name;
        }
        if (letters(address).contains(letters(name))) {
            return address; // "GAK Scena Muzyczna" + "GAK. Scena Muzyczna, ul. Nowiny 2b" - bez powtórzenia
        }
        return name + ", " + address;
    }

    /** Tylko litery i cyfry, małe - do porównań "to samo, inaczej zapisane". */
    private static String letters(String text) {
        return text == null ? "" : text.toLowerCase(PL).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private String time(OffsetDateTime time) {
        return PlanTexts.hour(local(time));
    }

    private ZonedDateTime local(OffsetDateTime time) {
        return time.atZoneSameInstant(zone);
    }

    static String shorten(String text, int max) {
        if (text == null) {
            return "";
        }
        String clean = text.strip();
        return clean.length() <= max ? clean : clean.substring(0, max - 1).strip() + "…";
    }

    /** 1 punkt, 2-4 punkty, 5+ punktów (12-14 punktów). */
    static String points(int n) {
        if (n == 1) {
            return "punkt";
        }
        int lastTwo = n % 100;
        int last = n % 10;
        return last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14) ? "punkty" : "punktów";
    }

    private static Map<String, EventItem> byId(PlanResponse plan) {
        Map<String, EventItem> byId = new HashMap<>();
        events(plan.items()).forEach(e -> byId.putIfAbsent(e.eventId(), e));
        return byId;
    }

    private static List<EventItem> events(List<PlanItem> items) {
        return items.stream().filter(EventItem.class::isInstance).map(EventItem.class::cast).toList();
    }

    private static String join(List<String> lines, String last) {
        return String.join("\n", withLine(lines, last));
    }

    private static List<String> withLine(List<String> lines, String line) {
        List<String> copy = new ArrayList<>(lines);
        copy.add(line);
        return copy;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
