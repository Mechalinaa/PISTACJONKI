package pl.smartapp.backend.planner;

import pl.smartapp.backend.districts.SearchText;
import pl.smartapp.backend.events.CategorySynonyms;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.events.dto.EventFilter.AudienceGroup;
import pl.smartapp.backend.planner.PlanParams.Interest;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Żądanie planu -> konkretne parametry + znormalizowana kopia żądania do odpowiedzi (pole "request").
 * Czysta Java: "teraz" bierzemy z wstrzykniętego Clock, dzielnicę rozwiązuje wcześniej PlanService.
 *
 * Wartości domyślne (to ustawienia ZAPYTANIA, nie dane wydarzeń, więc domyślne wartości są tu w porządku):
 *  - from: teraz zaokrąglone w górę do 15 min; gdy podano tylko "to" na inny dzień niż dziś - 10:00 tego dnia,
 *  - to: 22:00 dnia "from" (gdy from >= 22:00 - północ),
 *  - maxDistanceKm: 10 km, gdy jest punkt startu,
 *  - maxEvents: 4 (najwyżej 5).
 */
public final class PlanRequestNormalizer {

    static final LocalTime DEFAULT_END = LocalTime.of(22, 0);
    static final LocalTime DEFAULT_FUTURE_START = LocalTime.of(10, 0);
    static final double DEFAULT_MAX_DISTANCE_KM = 10;
    static final int DEFAULT_MAX_EVENTS = 4;
    static final Duration MAX_WINDOW = Duration.ofHours(24);
    static final int ROUND_TO_MINUTES = 15;
    private static final Pattern LANG = Pattern.compile("[a-z]{2}");
    private static final int MIN_KEYWORD_LENGTH = 3;

    public record Normalized(PlanRequest request, PlanParams params) {
    }

    private final Clock clock;
    private final ZoneId zone;

    public PlanRequestNormalizer(Clock clock, ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
    }

    public ZoneId zone() {
        return zone;
    }

    public ZonedDateTime now() {
        return ZonedDateTime.now(clock.withZone(zone));
    }

    /**
     * Punkt ze współrzędnych żądania; null = nie podano współrzędnych (wtedy liczy się district).
     * lat bez lng (lub odwrotnie) = 400.
     */
    public static StartLocation coordinates(StartPoint start) {
        if (start == null || (start.lat() == null && start.lng() == null)) {
            return null;
        }
        if (start.lat() == null || start.lng() == null) {
            throw new PlanValidationException("INVALID_START", "start: lat i lng trzeba podać razem (albo samo district).");
        }
        String label = start.district() == null || start.district().isBlank() ? "podany punkt" : start.district().trim();
        return new StartLocation(label, start.lat(), start.lng());
    }

    /** @param start punkt startu już rozwiązany (współrzędne albo dzielnica); null = bez startu */
    public Normalized normalize(PlanRequest request, StartLocation start) {
        ZonedDateTime[] window = window(request);
        ZonedDateTime from = window[0];
        ZonedDateTime to = window[1];

        List<String> interestLabels = distinctTrimmed(request.interests());
        List<Interest> interests = interestLabels.stream().map(PlanRequestNormalizer::interest)
                .filter(i -> i.category() != null || i.keyword().length() >= MIN_KEYWORD_LENGTH)
                .toList();
        Set<Need> needs = needs(request.needs());
        List<String> lang = lang(request.lang());
        String audience = audience(request.audience());
        Double maxDistanceKm = start == null ? null
                : (request.maxDistanceKm() == null ? DEFAULT_MAX_DISTANCE_KM : request.maxDistanceKm());
        int maxEvents = request.maxEvents() == null ? DEFAULT_MAX_EVENTS : request.maxEvents();
        if (maxEvents < 1 || maxEvents > PlanRequest.MAX_EVENTS) {
            throw new PlanValidationException("INVALID_PARAMETER", "maxEvents musi być w zakresie 1-" + PlanRequest.MAX_EVENTS + ".");
        }
        BigDecimal budget = request.budget();
        if (budget != null && budget.signum() < 0) {
            throw new PlanValidationException("INVALID_PARAMETER", "budget nie może być ujemny.");
        }
        List<String> excluded = distinctTrimmed(request.excludeEventIds());
        boolean indoorOnly = Boolean.TRUE.equals(request.indoorOnly());

        PlanRequest echo = new PlanRequest(
                start == null ? null : new StartPoint(start.label(), start.lat(), start.lng()),
                from.toOffsetDateTime(), to.toOffsetDateTime(), budget, interestLabels,
                needs.stream().map(Need::code).toList(), maxDistanceKm, excluded, lang, audience, indoorOnly, maxEvents,
                profileIds(request.profileIds()), request.groupId());
        PlanParams params = new PlanParams(start, from, to, budget, interests, needs, maxDistanceKm,
                new LinkedHashSet<>(excluded), lang, audienceGroups(audience), indoorOnly, maxEvents);
        return new Normalized(echo, params);
    }

    /** Bez null i duplikatów; pusta lista -> null (plan bez profilu). */
    static List<UUID> profileIds(List<UUID> values) {
        if (values == null) {
            return null;
        }
        List<UUID> ids = values.stream().filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? null : ids;
    }

    // ---------------------------------------------------------------- okno czasu

    private ZonedDateTime[] window(PlanRequest request) {
        ZonedDateTime now = now();
        ZonedDateTime from = request.from() == null ? null : request.from().atZoneSameInstant(zone);
        ZonedDateTime to = request.to() == null ? null : request.to().atZoneSameInstant(zone);
        if (from == null) {
            from = to != null && to.toLocalDate().isAfter(now.toLocalDate())
                    && !to.toLocalTime().equals(LocalTime.MIDNIGHT)
                    ? to.toLocalDate().atTime(DEFAULT_FUTURE_START).atZone(zone)
                    : roundUp(now);
        }
        if (to == null) {
            LocalDate day = from.toLocalDate();
            ZonedDateTime evening = day.atTime(DEFAULT_END).atZone(zone);
            to = from.isBefore(evening) ? evening : day.plusDays(1).atStartOfDay(zone);
        }
        if (!from.isBefore(to)) {
            throw new PlanValidationException("INVALID_TIME_WINDOW",
                    "from musi być wcześniej niż to (dostałem " + from.toOffsetDateTime() + " – " + to.toOffsetDateTime()
                            + "). Bez from/to plan liczymy od teraz do 22:00.");
        }
        if (Duration.between(from, to).compareTo(MAX_WINDOW) > 0) {
            throw new PlanValidationException("INVALID_TIME_WINDOW", "Plan obejmuje najwyżej 24 godziny (jeden dzień).");
        }
        return new ZonedDateTime[]{from, to};
    }

    static ZonedDateTime roundUp(ZonedDateTime time) {
        ZonedDateTime truncated = time.truncatedTo(ChronoUnit.MINUTES);
        if (truncated.isBefore(time)) {
            truncated = truncated.plusMinutes(1);
        }
        int remainder = truncated.getMinute() % ROUND_TO_MINUTES;
        return remainder == 0 ? truncated : truncated.plusMinutes(ROUND_TO_MINUTES - remainder);
    }

    // ---------------------------------------------------------------- listy

    static Interest interest(String label) {
        String key = SearchText.normalize(label);
        Optional<EventCategory> category = CategorySynonyms.find(key);
        return new Interest(label, category.orElse(null), key);
    }

    static Set<Need> needs(List<String> values) {
        Set<Need> result = EnumSet.noneOf(Need.class);
        List<String> unknown = new ArrayList<>();
        for (String value : distinctTrimmed(values)) {
            Need.parse(value).ifPresentOrElse(result::add, () -> unknown.add(value));
        }
        if (!unknown.isEmpty()) {
            throw new PlanValidationException("INVALID_PARAMETER",
                    "Nieznane needs: " + String.join(", ", unknown) + ". Dozwolone: " + String.join(", ", Need.codes()) + ".",
                    Map.of("supportedNeeds", Need.codes()));
        }
        return result;
    }

    static List<String> lang(List<String> values) {
        List<String> codes = new ArrayList<>();
        for (String value : distinctTrimmed(values)) {
            String code = value.toLowerCase();
            if (!LANG.matcher(code).matches()) {
                throw new PlanValidationException("INVALID_PARAMETER",
                        "lang to kody ISO 639-1, np. pl, en, uk (dostałem '" + value + "').");
            }
            if (!codes.contains(code)) {
                codes.add(code);
            }
        }
        return List.copyOf(codes);
    }

    static String audience(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return AudienceGroup.fromValue(value).value();
        } catch (IllegalArgumentException e) {
            throw new PlanValidationException("INVALID_PARAMETER",
                    "audience przyjmuje: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi (dostałem '" + value + "').");
        }
    }

    /** "dzieci" szuka też wydarzeń rodzinnych - źródła często oznaczają zajęcia dla dzieci tylko jako rodzinne. */
    static List<String> audienceGroups(String audience) {
        if (audience == null) {
            return List.of();
        }
        return audience.equals("dzieci") ? List.of("dzieci", "rodziny") : List.of(audience);
    }

    static List<String> distinctTrimmed(List<String> values) {
        if (values == null) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                result.add(value.trim());
            }
        }
        return List.copyOf(result);
    }
}
