package pl.smartapp.backend.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.districts.SearchText;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.events.dto.EventFilter.AudienceGroup;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zamienia proste parametry od modelu językowego ("tomorrow", "18", "Zaspa", "koncert")
 * na konkretne zapytanie: okno czasu w strefie Europe/Warsaw, punkt startu, kategorie z kontraktu.
 *
 * Zasada: przyjmujemy oczywiste warianty (dziś/jutro po polsku, "18:30", synonimy kategorii),
 * ale niczego nie zgadujemy. Nieznana kategoria czy zła liczba = 400 z czytelnym zdaniem dla modelu;
 * nieznana dzielnica = brak wyników + podpowiedzi (didYouMean), bo to częsty przypadek w rozmowie.
 */
@Component
class AgentQueryParser {

    static final double DEFAULT_RADIUS_KM = 5;
    static final double MAX_RADIUS_KM = 50;
    static final int DEFAULT_LIMIT = 5;
    static final int MAX_LIMIT = 10;
    private static final int END_OF_DAY = 24 * 60;

    /** Punkt startu: etykieta do powtórzenia przez agenta + współrzędne. */
    record Start(String label, double lat, double lng) {
    }

    /**
     * Gotowe zapytanie. from/to = okno w danym dniu (to wyłącznie). unknownDistrict != null oznacza,
     * że nie rozpoznaliśmy dzielnicy - wtedy nie szukamy, tylko zwracamy didYouMean.
     */
    record AgentQuery(
            LocalDate date,
            ZonedDateTime from,
            ZonedDateTime to,
            Start start,
            Double radiusKm,
            List<EventCategory> categories,
            BigDecimal maxPrice,
            Boolean free,
            Boolean indoor,
            List<AudienceGroup> audience, // pusta lista = bez filtra
            List<String> lang,
            int limit,
            String unknownDistrict,
            List<String> didYouMean
    ) {
    }

    /**
     * Synonimy kategorii - tylko oczywiste słowa, które padają w rozmowie. Klucze po SearchText.normalize.
     * Wartości kontraktu (muzyka, teatr, ...) są rozpoznawane zawsze, więc tu ich nie powtarzamy.
     */
    static final Map<String, EventCategory> CATEGORY_SYNONYMS = Map.ofEntries(
            Map.entry("koncert", EventCategory.MUZYKA), Map.entry("koncerty", EventCategory.MUZYKA),
            Map.entry("muzyczne", EventCategory.MUZYKA), Map.entry("music", EventCategory.MUZYKA),
            Map.entry("concert", EventCategory.MUZYKA),
            Map.entry("spektakl", EventCategory.TEATR), Map.entry("przedstawienie", EventCategory.TEATR),
            Map.entry("theatre", EventCategory.TEATR), Map.entry("theater", EventCategory.TEATR),
            Map.entry("kino", EventCategory.FILM), Map.entry("seans", EventCategory.FILM),
            Map.entry("movie", EventCategory.FILM), Map.entry("cinema", EventCategory.FILM),
            Map.entry("wystawy", EventCategory.WYSTAWA), Map.entry("muzeum", EventCategory.WYSTAWA),
            Map.entry("galeria", EventCategory.WYSTAWA), Map.entry("exhibition", EventCategory.WYSTAWA),
            Map.entry("warsztat", EventCategory.WARSZTATY), Map.entry("zajecia", EventCategory.WARSZTATY),
            Map.entry("workshop", EventCategory.WARSZTATY),
            Map.entry("ruch", EventCategory.SPORT), Map.entry("gimnastyka", EventCategory.SPORT),
            Map.entry("joga", EventCategory.SPORT), Map.entry("yoga", EventCategory.SPORT),
            Map.entry("fitness", EventCategory.SPORT), Map.entry("sports", EventCategory.SPORT),
            Map.entry("spacery", EventCategory.SPACER), Map.entry("wycieczka", EventCategory.SPACER),
            Map.entry("zwiedzanie", EventCategory.SPACER), Map.entry("walk", EventCategory.SPACER),
            Map.entry("spotkania", EventCategory.SPOTKANIE), Map.entry("meeting", EventCategory.SPOTKANIE),
            Map.entry("wyklad", EventCategory.NAUKA), Map.entry("edukacja", EventCategory.NAUKA),
            Map.entry("lecture", EventCategory.NAUKA), Map.entry("science", EventCategory.NAUKA),
            Map.entry("potancowka", EventCategory.TANIEC), Map.entry("dance", EventCategory.TANIEC),
            Map.entry("ksiazka", EventCategory.LITERATURA), Map.entry("ksiazki", EventCategory.LITERATURA),
            Map.entry("czytanie", EventCategory.LITERATURA), Map.entry("books", EventCategory.LITERATURA));

    private static final Map<String, DayOfWeek> WEEKDAYS = Map.ofEntries(
            Map.entry("poniedzialek", DayOfWeek.MONDAY), Map.entry("monday", DayOfWeek.MONDAY),
            Map.entry("wtorek", DayOfWeek.TUESDAY), Map.entry("tuesday", DayOfWeek.TUESDAY),
            Map.entry("sroda", DayOfWeek.WEDNESDAY), Map.entry("wednesday", DayOfWeek.WEDNESDAY),
            Map.entry("czwartek", DayOfWeek.THURSDAY), Map.entry("thursday", DayOfWeek.THURSDAY),
            Map.entry("piatek", DayOfWeek.FRIDAY), Map.entry("friday", DayOfWeek.FRIDAY),
            Map.entry("sobota", DayOfWeek.SATURDAY), Map.entry("saturday", DayOfWeek.SATURDAY),
            Map.entry("niedziela", DayOfWeek.SUNDAY), Map.entry("sunday", DayOfWeek.SUNDAY),
            // biernik ("w środę", "w sobotę", "w niedzielę") - tak to zwykle pada w rozmowie
            Map.entry("srode", DayOfWeek.WEDNESDAY), Map.entry("sobote", DayOfWeek.SATURDAY),
            Map.entry("niedziele", DayOfWeek.SUNDAY));

    private static final Pattern HOUR = Pattern.compile("(\\d{1,2})(?:[:.](\\d{2}))?");
    private static final Pattern LANG = Pattern.compile("[a-z]{2}");

    private final Clock clock;
    private final ZoneId zone;
    private final DistrictResolver districtResolver;

    AgentQueryParser(Clock clock, @Value("${app.time-zone}") ZoneId zone, DistrictResolver districtResolver) {
        this.clock = clock;
        this.zone = zone;
        this.districtResolver = districtResolver;
    }

    ZoneId zone() {
        return zone;
    }

    LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    AgentQuery parse(AgentSearchParams p) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone)).truncatedTo(ChronoUnit.MINUTES);
        LocalDate today = now.toLocalDate();
        LocalDate date = parseDate(p.date(), today);

        int fromMinutes = p.fromHour() == null || p.fromHour().isBlank() ? 0 : parseHour("fromHour", p.fromHour());
        int toMinutes = p.toHour() == null || p.toHour().isBlank() ? END_OF_DAY : parseHour("toHour", p.toHour());
        if (fromMinutes >= toMinutes) {
            throw invalid("fromHour musi być wcześniej niż toHour (np. fromHour=12, toHour=20).");
        }
        ZonedDateTime from = atWallClock(date, fromMinutes);
        ZonedDateTime to = atWallClock(date, toMinutes);
        // Dziś nie proponujemy rzeczy, które już się skończyły: okno zaczyna się najwcześniej "teraz".
        if (date.equals(today) && from.isBefore(now)) {
            from = now;
        }

        Double lat = parseDouble("lat", p.lat(), -90, 90);
        Double lng = parseDouble("lng", p.lng(), -180, 180);
        if ((lat == null) != (lng == null)) {
            throw invalid("lat i lng trzeba podać razem (albo zamiast nich district).");
        }
        Double radius = parseDouble("radiusKm", p.radiusKm(), 0.1, MAX_RADIUS_KM);

        Start start = null;
        String unknownDistrict = null;
        List<String> didYouMean = List.of();
        String district = blankToNull(p.district());
        if (lat != null) {
            // Współrzędne są dokładniejsze niż środek dzielnicy - mają pierwszeństwo.
            start = new Start(district != null ? district : "podany punkt", lat, lng);
        } else if (district != null) {
            DistrictResolver.Resolution resolution = districtResolver.resolve(district);
            if (resolution instanceof DistrictResolver.Match match) {
                start = new Start(match.label(), match.lat(), match.lng());
            } else if (resolution instanceof DistrictResolver.NoMatch noMatch) {
                unknownDistrict = district;
                didYouMean = noMatch.suggestions();
            }
        }
        // Promień ma sens tylko z punktem startu; bez niego go pomijamy (zamiast przerywać rozmowę błędem).
        Double radiusKm = start == null ? null : (radius == null ? DEFAULT_RADIUS_KM : radius);

        return new AgentQuery(date, from, to, start, radiusKm,
                parseCategories(p.categories()),
                parseDecimal("maxPrice", p.maxPrice()),
                parseBoolean("free", p.free()),
                parseBoolean("indoor", p.indoor()),
                parseAudience(p.audience()),
                parseLang(p.lang()),
                parseLimit(p.limit()),
                unknownDistrict, didYouMean);
    }

    // ---------------------------------------------------------------- data i godziny

    LocalDate parseDate(String value, LocalDate today) {
        String key = SearchText.normalize(value);
        if (key.isEmpty() || key.equals("today") || key.equals("dzis") || key.equals("dzisiaj")) {
            return today;
        }
        if (key.equals("tomorrow") || key.equals("jutro")) {
            return today.plusDays(1);
        }
        if (key.equals("pojutrze") || key.equals("day after tomorrow")) {
            return today.plusDays(2);
        }
        DayOfWeek weekday = WEEKDAYS.get(key.startsWith("w ") ? key.substring(2) : key);
        if (weekday != null) {
            return today.with(TemporalAdjusters.nextOrSame(weekday)); // najbliższy taki dzień, także dziś
        }
        try {
            LocalDate date = LocalDate.parse(value.trim());
            if (date.isBefore(today)) {
                throw invalid("date jest w przeszłości (" + date + "). Podaj dzisiejszą lub przyszłą datę.");
            }
            return date;
        } catch (DateTimeParseException e) {
            throw invalid("Nieznana wartość date: '" + value + "'. Użyj today, tomorrow, nazwy dnia tygodnia albo RRRR-MM-DD.");
        }
    }

    /** "18" -> 18:00, "18:30" / "18.30" -> 18:30, "24" -> koniec dnia. Wynik w minutach od północy. */
    static int parseHour(String name, String value) {
        Matcher m = HOUR.matcher(value.trim());
        if (!m.matches()) {
            throw invalid(name + " musi być godziną 0-24, np. 18 albo 18:30 (dostałem '" + value + "').");
        }
        int hour = Integer.parseInt(m.group(1));
        int minute = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        int total = hour * 60 + minute;
        if (minute > 59 || total > END_OF_DAY) {
            throw invalid(name + " musi być godziną 0-24, np. 18 albo 18:30 (dostałem '" + value + "').");
        }
        return total;
    }

    // ---------------------------------------------------------------- kategorie i grupy

    static List<EventCategory> parseCategories(String value) {
        if (blankToNull(value) == null) {
            return List.of();
        }
        Set<EventCategory> result = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        for (String part : value.split("[,;]")) {
            String key = SearchText.normalize(part);
            if (key.isEmpty()) {
                continue;
            }
            Optional<EventCategory> category = EventCategory.find(key)
                    .or(() -> Optional.ofNullable(CATEGORY_SYNONYMS.get(key)));
            category.ifPresentOrElse(result::add, () -> unknown.add(part.trim()));
        }
        if (!unknown.isEmpty()) {
            throw invalid("Nieznane kategorie: " + String.join(", ", unknown) + ". Dozwolone: "
                    + String.join(", ", Arrays.stream(EventCategory.values()).map(EventCategory::value).toList())
                    + ". Możesz też pominąć categories.");
        }
        return List.copyOf(result);
    }

    /**
     * Grupa docelowa z rozmowy → grupy audience.groups z EVENT_SCHEMA.md (filtr "dowolna z podanych").
     * "dzieci" szuka też wydarzeń rodzinnych - źródła często oznaczają zajęcia dla dzieci tylko jako rodzinne.
     */
    static List<AudienceGroup> parseAudience(String value) {
        String key = SearchText.normalize(value);
        return switch (key) {
            case "" -> List.of();
            case "family", "rodzina", "rodziny", "rodzinne" -> List.of(AudienceGroup.RODZINY);
            case "dzieci", "dziecko", "kids", "children" -> List.of(AudienceGroup.DZIECI, AudienceGroup.RODZINY);
            case "senior", "seniorzy", "seniors", "seniorka" -> List.of(AudienceGroup.SENIORZY);
            case "mlodziez", "youth", "teens" -> List.of(AudienceGroup.MLODZIEZ);
            case "dorosli", "adults" -> List.of(AudienceGroup.DOROSLI);
            case "gluchi", "gluche", "deaf", "pjm" -> List.of(AudienceGroup.GLUCHI);
            default -> throw invalid("audience przyjmuje: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi (dostałem '"
                    + value + "').");
        };
    }

    static List<String> parseLang(String value) {
        if (blankToNull(value) == null) {
            return List.of();
        }
        List<String> codes = new ArrayList<>();
        for (String part : value.split(",")) {
            String code = part.trim().toLowerCase();
            if (code.isEmpty()) {
                continue;
            }
            if (!LANG.matcher(code).matches()) {
                throw invalid("lang to kody ISO 639-1, np. pl, en, uk (dostałem '" + part.trim() + "').");
            }
            codes.add(code);
        }
        return List.copyOf(codes);
    }

    // ---------------------------------------------------------------- liczby

    static int parseLimit(String value) {
        if (blankToNull(value) == null) {
            return DEFAULT_LIMIT;
        }
        String trimmed = value.trim();
        if (!trimmed.matches("[+-]?\\d+")) {
            throw invalid("limit musi być liczbą 1-" + MAX_LIMIT + ".");
        }
        // Poza zakresem przycinamy - to nie błąd rozmówcy. Liczbę porównujemy jako BigInteger,
        // żeby np. limit=99999999999 (ponad zakres int) też dało MAX_LIMIT, a nie błąd "to nie liczba".
        java.math.BigInteger limit = new java.math.BigInteger(trimmed);
        if (limit.compareTo(java.math.BigInteger.ONE) < 0) {
            return 1;
        }
        return limit.compareTo(java.math.BigInteger.valueOf(MAX_LIMIT)) > 0 ? MAX_LIMIT : limit.intValue();
    }

    /**
     * Godzina "z zegarka" w danym dniu. Nie używamy atStartOfDay().plusMinutes(): w dniu zmiany czasu
     * dodawanie minut liczy czas rzeczywisty, więc 18:00 wychodziło 19:00 (marzec) albo koniec dnia 23:00 (październik).
     * 24:00 = początek następnego dnia.
     */
    private ZonedDateTime atWallClock(LocalDate date, int minutesOfDay) {
        if (minutesOfDay >= 24 * 60) {
            return date.plusDays(1).atStartOfDay(zone);
        }
        return date.atTime(java.time.LocalTime.of(minutesOfDay / 60, minutesOfDay % 60)).atZone(zone);
    }

    static Double parseDouble(String name, String value, double min, double max) {
        if (blankToNull(value) == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value.trim().replace(',', '.'));
            if (Double.isNaN(parsed) || parsed < min || parsed > max) {
                throw invalid(name + " musi być w zakresie " + min + "–" + max + ".");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw invalid(name + " musi być liczbą (dostałem '" + value + "').");
        }
    }

    static BigDecimal parseDecimal(String name, String value) {
        if (blankToNull(value) == null) {
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(value.trim().replace(',', '.'));
            if (parsed.signum() < 0) {
                throw invalid(name + " nie może być ujemne.");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw invalid(name + " musi być kwotą w złotych, np. 50 (dostałem '" + value + "').");
        }
    }

    static Boolean parseBoolean(String name, String value) {
        String key = SearchText.normalize(value);
        return switch (key) {
            case "" -> null;
            case "true", "tak", "yes", "1" -> true;
            case "false", "nie", "no", "0" -> false;
            default -> throw invalid(name + " przyjmuje true albo false (dostałem '" + value + "').");
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException invalid(String detail) {
        return ApiException.badRequest("INVALID_PARAMETER", detail);
    }
}
