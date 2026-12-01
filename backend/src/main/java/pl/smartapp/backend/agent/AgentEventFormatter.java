package pl.smartapp.backend.agent;

import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Zamienia pola wydarzenia na krótkie teksty do przeczytania na głos. NICZEGO NIE DOPISUJE:
 * każdy tekst powstaje z jednego pola EventDto, a brak wartości (null) zawsze daje "brak danych".
 *
 * Najważniejsze reguły (regulamin: AI nie może wymyślać godzin ani cen):
 *  - timeKnown = false -> godzina 00:00 w start jest sztuczna; podajemy tylko datę + "godzina: brak danych"
 *    (i ewentualnie oryginalny tekst ze źródła: "źródło podaje: ...");
 *  - price.min = null NIE znaczy "za darmo" - wtedy "brak danych o cenie", nigdy "0 zł";
 *  - dostępność: wymieniamy tylko pola z wartością tak/nie, resztę zbiorczo jako "brak danych".
 *
 * Klasa bez Springa i bez zegara systemowego ("dziś" przychodzi z zewnątrz) - łatwa do testów.
 */
final class AgentEventFormatter {

    static final String NO_DATA = "brak danych";
    private static final int DESCRIPTION_LIMIT = 400;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private static final String[] WEEKDAYS = {
            "poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota", "niedziela"};
    /** Dopełniacz: "3 grudnia", nie "3 grudzień". */
    private static final String[] MONTHS_GENITIVE = {
            "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
            "lipca", "sierpnia", "września", "października", "listopada", "grudnia"};

    private static final Map<String, Function<AccessibilityDto, Boolean>> ACCESSIBILITY = new LinkedHashMap<>();

    static {
        ACCESSIBILITY.put("dostęp dla wózków", AccessibilityDto::wheelchair);
        ACCESSIBILITY.put("winda", AccessibilityDto::elevator);
        ACCESSIBILITY.put("toaleta dostępna", AccessibilityDto::accessibleToilet);
        ACCESSIBILITY.put("pętla indukcyjna", AccessibilityDto::inductionLoop);
        ACCESSIBILITY.put("bez schodów", AccessibilityDto::stepFree);
        ACCESSIBILITY.put("tłumaczenie PJM", AccessibilityDto::signLanguage);
    }

    private static final Map<String, String> GROUPS = Map.of(
            "dzieci", "dzieci", "mlodziez", "młodzież", "dorosli", "dorośli",
            "seniorzy", "seniorzy", "rodziny", "rodziny", "gluchi", "osoby g/Głuche");

    private static final Map<String, String> LANGUAGES = Map.of(
            "pl", "polski", "en", "angielski", "uk", "ukraiński", "de", "niemiecki", "ru", "rosyjski");

    private final ZoneId zone;
    private final LocalDate today;

    AgentEventFormatter(ZoneId zone, LocalDate today) {
        this.zone = zone;
        this.today = today;
    }

    // ---------------------------------------------------------------- kiedy

    /**
     * "środa 3 grudnia, 15:30–17:00"; bez końca: "środa 3 grudnia, 15:30";
     * timeKnown=false: "środa 3 grudnia, godzina: brak danych (źródło podaje: 18:00-20:00)";
     * wielodniowe bez godzin: "w okresie od 4 marca do 16 grudnia (źródło nie podaje, w które dni), godzina: brak danych".
     * Dopisek o dniach jest celowy: bez niego model mówił „odbywa się dzisiaj”, choć źródło tego nie potwierdza.
     */
    String when(EventDto event) {
        ZonedDateTime start = event.start().atZoneSameInstant(zone);
        ZonedDateTime end = event.end() == null ? null : event.end().atZoneSameInstant(zone);
        boolean timeKnown = !Boolean.FALSE.equals(event.timeKnown());

        if (!timeKnown) {
            String dates = end != null && end.toLocalDate().isAfter(start.toLocalDate())
                    ? "w okresie od " + date(start.toLocalDate()) + " do " + date(end.toLocalDate())
                            + " (źródło nie podaje, w które dni)"
                    : dayAndDate(start.toLocalDate());
            String sourceTime = event.raw() == null ? null : blankToNull(event.raw().timeText());
            return dates + ", godzina: " + NO_DATA + (sourceTime == null ? "" : " (źródło podaje: " + sourceTime + ")");
        }

        String result = dayAndDate(start.toLocalDate()) + ", " + HOUR.format(start);
        if (end == null) {
            return result;
        }
        if (end.toLocalDate().equals(start.toLocalDate())) {
            return result + "–" + HOUR.format(end);
        }
        return result + " – " + dayAndDate(end.toLocalDate()) + ", " + HOUR.format(end);
    }

    String dayAndDate(LocalDate date) {
        return weekday(date.getDayOfWeek()) + " " + date(date);
    }

    /** "3 grudnia"; rok tylko, gdy inny niż bieżący ("4 marca 2027"). */
    String date(LocalDate date) {
        String text = date.getDayOfMonth() + " " + MONTHS_GENITIVE[date.getMonthValue() - 1];
        return date.getYear() == today.getYear() ? text : text + " " + date.getYear();
    }

    static String weekday(DayOfWeek day) {
        return WEEKDAYS[day.getValue() - 1];
    }

    static String hour(ZonedDateTime time) {
        return HOUR.format(time);
    }

    // ---------------------------------------------------------------- cena

    /**
     * isFree=true -> "bezpłatne"; liczby -> "30 zł" / "30–45 zł" / "do 45 zł";
     * isFree=false bez kwoty -> "płatne, brak danych o cenie"; nic -> "brak danych o cenie".
     * Nigdy nie zamieniamy null na 0.
     */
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

    /** 30.00 -> "30", 12.50 -> "12,50" (polski przecinek). */
    static String amount(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            return stripped.toPlainString();
        }
        return value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    // ---------------------------------------------------------------- dostępność

    /** "winda: tak; dostęp dla wózków: nie; brak danych: toaleta dostępna, pętla indukcyjna, ..." */
    static String accessibility(AccessibilityDto accessibility) {
        if (accessibility == null) {
            return "brak danych o dostępności";
        }
        List<String> known = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        ACCESSIBILITY.forEach((label, getter) -> {
            Boolean value = getter.apply(accessibility);
            if (value == null) {
                unknown.add(label);
            } else {
                known.add(label + ": " + (value ? "tak" : "nie"));
            }
        });
        if (known.isEmpty()) {
            return "brak danych o dostępności";
        }
        if (!unknown.isEmpty()) {
            known.add(NO_DATA + ": " + String.join(", ", unknown));
        }
        return String.join("; ", known);
    }

    // ---------------------------------------------------------------- pozostałe pola

    /** "Stacja Orunia, Dworcowa 9"; bez adresu: "Stacja Orunia (Orunia)". */
    static String place(EventDto.VenueDto venue) {
        if (venue == null) {
            return NO_DATA;
        }
        String address = blankToNull(venue.address());
        if (address != null && !venue.name().contains(address)) {
            return venue.name() + ", " + address;
        }
        String district = blankToNull(venue.district());
        if (address == null && district != null && !venue.name().contains(district)) {
            return venue.name() + " (" + district + ")";
        }
        return venue.name();
    }

    static String indoor(Boolean indoor) {
        if (indoor == null) {
            return NO_DATA;
        }
        return indoor ? "pod dachem" : "na zewnątrz";
    }

    static String registration(Boolean required) {
        if (required == null) {
            return NO_DATA;
        }
        return required ? "wymagane zapisy" : "bez zapisów";
    }

    static String languages(List<String> languages) {
        if (languages == null || languages.isEmpty()) {
            return NO_DATA; // [] = źródło nie podaje języka - nie zakładamy polskiego
        }
        return String.join(", ", languages.stream().map(code -> LANGUAGES.getOrDefault(code, code)).toList());
    }

    /** Tylko potwierdzone informacje: grupy ze źródła, wiek minimalny, flagi true. */
    static String audience(AudienceDto audience) {
        if (audience == null) {
            return NO_DATA;
        }
        List<String> parts = new ArrayList<>();
        if (audience.groups() != null && !audience.groups().isEmpty()) {
            parts.add(String.join(", ", audience.groups().stream().map(g -> GROUPS.getOrDefault(g, g)).toList()));
        }
        if (audience.ageMin() != null) {
            parts.add("od " + audience.ageMin() + " lat");
        }
        if (Boolean.TRUE.equals(audience.familyFriendly())) {
            parts.add("przyjazne rodzinom");
        }
        if (Boolean.TRUE.equals(audience.seniorFriendly())) {
            parts.add("przyjazne seniorom");
        }
        return parts.isEmpty() ? NO_DATA : String.join("; ", parts);
    }

    /**
     * Opis skrócony do ~400 znaków: ucinamy po ostatnim pełnym zdaniu, a gdy zdania są za długie -
     * po słowie z "…". Nowe linie zamieniamy na spacje (to tekst do czytania, nie do wyświetlenia).
     */
    static String shortDescription(String description) {
        String text = blankToNull(description);
        if (text == null) {
            return null;
        }
        text = text.replaceAll("\\s+", " ").trim();
        if (text.length() <= DESCRIPTION_LIMIT) {
            return text;
        }
        String head = text.substring(0, DESCRIPTION_LIMIT);
        int sentenceEnd = -1;
        for (int i = head.length() - 1; i >= 0; i--) {
            char c = head.charAt(i);
            if ((c == '.' || c == '!' || c == '?' || c == '…')
                    && (i + 1 == head.length() || head.charAt(i + 1) == ' ')) {
                sentenceEnd = i;
                break;
            }
        }
        if (sentenceEnd >= DESCRIPTION_LIMIT / 4) {
            return head.substring(0, sentenceEnd + 1);
        }
        int space = head.lastIndexOf(' ');
        return (space > 0 ? head.substring(0, space) : head) + "…";
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
