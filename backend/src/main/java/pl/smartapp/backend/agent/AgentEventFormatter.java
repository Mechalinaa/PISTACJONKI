package pl.smartapp.backend.agent;

import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;

import java.math.BigDecimal;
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

    private static final Map<AgentText, Function<AccessibilityDto, Boolean>> ACCESSIBILITY = new LinkedHashMap<>();

    static {
        ACCESSIBILITY.put(AgentText.ACC_WHEELCHAIR, AccessibilityDto::wheelchair);
        ACCESSIBILITY.put(AgentText.ACC_ELEVATOR, AccessibilityDto::elevator);
        ACCESSIBILITY.put(AgentText.ACC_TOILET, AccessibilityDto::accessibleToilet);
        ACCESSIBILITY.put(AgentText.ACC_INDUCTION_LOOP, AccessibilityDto::inductionLoop);
        ACCESSIBILITY.put(AgentText.ACC_STEP_FREE, AccessibilityDto::stepFree);
        ACCESSIBILITY.put(AgentText.ACC_SIGN_LANGUAGE, AccessibilityDto::signLanguage);
    }

    private static final Map<String, AgentText> GROUPS = Map.of(
            "dzieci", AgentText.GROUP_DZIECI, "mlodziez", AgentText.GROUP_MLODZIEZ, "dorosli", AgentText.GROUP_DOROSLI,
            "seniorzy", AgentText.GROUP_SENIORZY, "rodziny", AgentText.GROUP_RODZINY, "gluchi", AgentText.GROUP_GLUCHI);

    private static final Map<String, AgentText> LANGUAGES = Map.of(
            "pl", AgentText.LANG_PL, "en", AgentText.LANG_EN, "uk", AgentText.LANG_UK,
            "de", AgentText.LANG_DE, "ru", AgentText.LANG_RU);

    private final ZoneId zone;
    private final LocalDate today;
    private final ReplyLang lang;

    AgentEventFormatter(ZoneId zone, LocalDate today) {
        this(zone, today, ReplyLang.PL);
    }

    AgentEventFormatter(ZoneId zone, LocalDate today, ReplyLang lang) {
        this.zone = zone;
        this.today = today;
        this.lang = lang;
    }

    ReplyLang lang() {
        return lang;
    }

    String text(AgentText key, Object... args) {
        return key.format(lang, args);
    }

    // ---------------------------------------------------------------- kiedy

    /**
     * "środa 3 grudnia, 15:30–17:00"; bez końca: "środa 3 grudnia, 15:30";
     * timeKnown=false: "środa 3 grudnia, godzina: brak danych (źródło podaje: 18:00-20:00)";
     * wielodniowe bez godzin: "w okresie od 4 marca do 16 grudnia (źródło nie podaje, w które dni), godzina: brak danych".
     * Dopisek o dniach jest celowy: bez niego model mówił „odbywa się dzisiaj”, choć źródło tego nie potwierdza.
     * EN: "Thursday, December 3, 15:30–17:00", UK: "четвер, 3 грудня, 15:30–17:00" (tekst ze źródła - w oryginale).
     */
    String when(EventDto event) {
        ZonedDateTime start = event.start().atZoneSameInstant(zone);
        ZonedDateTime end = event.end() == null ? null : event.end().atZoneSameInstant(zone);
        boolean timeKnown = !Boolean.FALSE.equals(event.timeKnown());

        if (!timeKnown) {
            String dates = end != null && end.toLocalDate().isAfter(start.toLocalDate())
                    ? text(AgentText.WHEN_PERIOD, date(start.toLocalDate()), date(end.toLocalDate()))
                    : dayAndDate(start.toLocalDate());
            String sourceTime = event.raw() == null ? null : blankToNull(event.raw().timeText());
            return dates + text(AgentText.WHEN_TIME_UNKNOWN)
                    + (sourceTime == null ? "" : text(AgentText.WHEN_SOURCE_SAYS, sourceTime));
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
        return dayAndDate(date, false);
    }

    /** accusative = true: "Plan na środę 2 grudnia" / "План на середу, 2 грудня". */
    String dayAndDate(LocalDate date, boolean accusative) {
        return text(AgentText.DAY_AND_DATE, AgentText.weekday(lang, date.getDayOfWeek().getValue(), accusative), date(date));
    }

    /** "3 grudnia"; rok tylko, gdy inny niż bieżący ("4 marca 2027"). */
    String date(LocalDate date) {
        String text = text(AgentText.DATE, date.getDayOfMonth(), AgentText.month(lang, date.getMonthValue()));
        return date.getYear() == today.getYear() ? text : text(AgentText.DATE_WITH_YEAR, text, date.getYear());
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
    String price(PriceDto price) {
        if (price == null) {
            return text(AgentText.PRICE_NONE);
        }
        return price(price.min(), price.max(), price.isFree());
    }

    String price(BigDecimal min, BigDecimal max, Boolean isFree) {
        if (Boolean.TRUE.equals(isFree)) {
            return text(AgentText.PRICE_FREE);
        }
        if (min != null) {
            if (max != null && max.compareTo(min) > 0) {
                return text(AgentText.PRICE_RANGE, amount(min), amount(max), currency(max));
            }
            return text(AgentText.PRICE_AMOUNT, amount(min), currency(min));
        }
        if (max != null) {
            return text(AgentText.PRICE_UP_TO, amount(max), currency(max));
        }
        return text(Boolean.FALSE.equals(isFree) ? AgentText.PRICE_PAID_UNKNOWN : AgentText.PRICE_NONE);
    }

    private static final java.util.regex.Pattern PL_AMOUNT = java.util.regex.Pattern.compile("\\d+(?:,\\d{2})?");

    /**
     * Gotowy polski tekst ceny z plannera (np. zamiennik w planie B ma tylko tekst) -> język rozmówcy.
     * Rozpoznajemy tylko nasze szablony (PlanTexts.price); cokolwiek innego zostaje bez zmian.
     */
    String priceText(String plText) {
        if (plText == null || lang == ReplyLang.PL) {
            return plText;
        }
        for (AgentText key : List.of(AgentText.PRICE_FREE, AgentText.PRICE_NONE, AgentText.PRICE_PAID_UNKNOWN)) {
            if (key.pl().equals(plText)) {
                return text(key);
            }
        }
        java.util.regex.Matcher range = java.util.regex.Pattern.compile("(" + PL_AMOUNT + ")–(" + PL_AMOUNT + ") zł").matcher(plText);
        if (range.matches()) {
            return price(plAmount(range.group(1)), plAmount(range.group(2)), false);
        }
        java.util.regex.Matcher upTo = java.util.regex.Pattern.compile("do (" + PL_AMOUNT + ") zł").matcher(plText);
        if (upTo.matches()) {
            return price(null, plAmount(upTo.group(1)), null);
        }
        java.util.regex.Matcher single = java.util.regex.Pattern.compile("(" + PL_AMOUNT + ") zł").matcher(plText);
        if (single.matches()) {
            return price(plAmount(single.group(1)), null, false);
        }
        return plText;
    }

    private static BigDecimal plAmount(String text) {
        return new BigDecimal(text.replace(',', '.'));
    }

    /** "zł" / "zloty" / po ukraińsku odmienione: 1 злотий, 2 злоті, 5 злотих, 12,50 злотого. */
    private String currency(BigDecimal value) {
        if (value.stripTrailingZeros().scale() > 0) {
            return AgentText.ZLOTY_FRACTION.get(lang);
        }
        return AgentText.plural(lang, value.longValue(), AgentText.ZLOTY_ONE, AgentText.ZLOTY_FEW, AgentText.ZLOTY_MANY);
    }

    /** 30.00 -> "30", 12.50 -> "12,50" (polski i ukraiński przecinek; po angielsku "12.50"). */
    String amount(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            return stripped.toPlainString();
        }
        return decimal(value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
    }

    /** Separator dziesiętny w języku rozmówcy: "2.5" -> "2,5" (PL/UK) albo bez zmian (EN). */
    String decimal(String withDot) {
        return lang == ReplyLang.EN ? withDot : withDot.replace('.', ',');
    }

    // ---------------------------------------------------------------- dostępność

    /** "winda: tak; dostęp dla wózków: nie; brak danych: toaleta dostępna, pętla indukcyjna, ..." */
    String accessibility(AccessibilityDto accessibility) {
        if (accessibility == null) {
            return text(AgentText.ACC_NONE);
        }
        List<String> known = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        ACCESSIBILITY.forEach((label, getter) -> {
            Boolean value = getter.apply(accessibility);
            if (value == null) {
                unknown.add(text(label));
            } else {
                known.add(text(label) + ": " + text(value ? AgentText.YES : AgentText.NO));
            }
        });
        if (known.isEmpty()) {
            return text(AgentText.ACC_NONE);
        }
        if (!unknown.isEmpty()) {
            known.add(text(AgentText.NO_DATA) + ": " + String.join(", ", unknown));
        }
        return String.join("; ", known);
    }

    // ---------------------------------------------------------------- pozostałe pola

    /** "Stacja Orunia, Dworcowa 9"; bez adresu: "Stacja Orunia (Orunia)". Nazwy i adresy zawsze w oryginale. */
    String place(EventDto.VenueDto venue) {
        if (venue == null) {
            return text(AgentText.NO_DATA);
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

    String indoor(Boolean indoor) {
        if (indoor == null) {
            return text(AgentText.NO_DATA);
        }
        return text(indoor ? AgentText.INDOOR : AgentText.OUTDOOR);
    }

    String registration(Boolean required) {
        if (required == null) {
            return text(AgentText.NO_DATA);
        }
        return text(required ? AgentText.REGISTRATION_REQUIRED : AgentText.REGISTRATION_NONE);
    }

    String languages(List<String> languages) {
        if (languages == null || languages.isEmpty()) {
            return text(AgentText.NO_DATA); // [] = źródło nie podaje języka - nie zakładamy polskiego
        }
        return String.join(", ", languages.stream()
                .map(code -> LANGUAGES.containsKey(code) ? text(LANGUAGES.get(code)) : code).toList());
    }

    /** Kategoria z kontraktu: PL bez zmian ("muzyka"), EN/UK nazwa ("music", "музика"). */
    String category(String value) {
        return AgentText.category(value, lang);
    }

    /** Tylko potwierdzone informacje: grupy ze źródła, wiek minimalny, flagi true. */
    String audience(AudienceDto audience) {
        if (audience == null) {
            return text(AgentText.NO_DATA);
        }
        List<String> parts = new ArrayList<>();
        if (audience.groups() != null && !audience.groups().isEmpty()) {
            parts.add(String.join(", ", audience.groups().stream()
                    .map(g -> GROUPS.containsKey(g) ? text(GROUPS.get(g)) : g).toList()));
        }
        if (audience.ageMin() != null) {
            parts.add(text(AgentText.AGE_FROM, audience.ageMin()));
        }
        if (Boolean.TRUE.equals(audience.familyFriendly())) {
            parts.add(text(AgentText.FAMILY_FRIENDLY));
        }
        if (Boolean.TRUE.equals(audience.seniorFriendly())) {
            parts.add(text(AgentText.SENIOR_FRIENDLY));
        }
        return parts.isEmpty() ? text(AgentText.NO_DATA) : String.join("; ", parts);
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
