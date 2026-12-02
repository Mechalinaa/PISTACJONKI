package pl.smartapp.backend.planner;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventFilter;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.planner.PlanRequestNormalizer.Normalized;
import pl.smartapp.backend.labels.LabelLanguage;
import pl.smartapp.backend.profiles.CombinedProfileService;
import pl.smartapp.backend.profiles.dto.CombinedProfileRequest;
import pl.smartapp.backend.weather.WeatherAssessor;
import pl.smartapp.backend.weather.WeatherInfo;
import pl.smartapp.backend.weather.WeatherProvider;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plan dnia: jedyna część plannera, która zna Springa. Pobiera dane i woła czystą logikę:
 *  1. punkt startu: współrzędne z żądania albo dzielnica (DistrictResolver; nieznana = 400 z didYouMean),
 *  2. normalizacja żądania (PlanRequestNormalizer, zegar aplikacji),
 *  3. kandydaci: EventQueryService.search - wszystkie wydarzenia trwające w oknie, BEZ filtrów ceny, odległości
 *     i timeKnown; odrzuca je DayPlanner, żeby stats pokazały, ile i dlaczego odpadło,
 *  4. pogoda (WeatherProvider; awaria = plan bez pogody),
 *  5. DayPlanner + AdjustmentSuggester.
 * Z profileIds/groupId (tylko zalogowany): najpierw scalenie z profilem połączonym (ProfilePlanDefaults).
 * Bezstanowo: nic nie zapisujemy; zmiana planu = ponowne wyliczenie ze zmienionym żądaniem.
 */
@Slf4j
@Service
public class PlanService {

    static final int FETCH_LIMIT = EventFilter.MAX_LIMIT;

    private final EventQueryService events;
    private final DistrictResolver districts;
    private final WeatherProvider weatherProvider;
    private final PlanRequestNormalizer normalizer;
    private final AdjustCommandParser commands;
    private final CombinedProfileService combinedProfiles;
    private final DayPlanner planner = new DayPlanner();

    /** Planner bez profili (testy, użycie poza Springiem): żądanie z profileIds/groupId zakończy się błędem. */
    public PlanService(EventQueryService events, DistrictResolver districts, WeatherProvider weatherProvider, Clock clock,
                ZoneId zone) {
        this(events, districts, weatherProvider, clock, zone, null);
    }

    @Autowired
    public PlanService(EventQueryService events, DistrictResolver districts, WeatherProvider weatherProvider, Clock clock,
                @Value("${app.time-zone}") ZoneId zone, CombinedProfileService combinedProfiles) {
        this.combinedProfiles = combinedProfiles;
        this.events = events;
        this.districts = districts;
        this.weatherProvider = weatherProvider;
        this.normalizer = new PlanRequestNormalizer(clock, zone);
        this.commands = new AdjustCommandParser(zone);
    }

    /** Plan anonimowy (np. agent głosowy). Żądanie z profileIds/groupId bez użytkownika = 401. */
    public PlanResponse plan(PlanRequest request) {
        return plan(request, null);
    }

    /** @param userId zalogowany użytkownik albo null (anonimowo) */
    public PlanResponse plan(PlanRequest request, UUID userId) {
        return compute(request == null ? PlanRequest.empty() : request, userId).response();
    }

    public PlanResponse adjust(PlanRequest request, String command) {
        return adjust(request, command, null);
    }

    /** Zmiana planu poleceniem: liczymy obecny plan (kontekst: tytuły, odległości, ceny), zmieniamy żądanie, liczymy nowy. */
    public PlanResponse adjust(PlanRequest request, String command, UUID userId) {
        Computed current = compute(request == null ? PlanRequest.empty() : request, userId);
        PlanRequest changed = translated(() -> commands.apply(current.normalized().request(), command, current.plan()));
        return compute(changed, userId).response();
    }

    private record Computed(Normalized normalized, DayPlan plan, PlanResponse response) {
    }

    private Computed compute(PlanRequest raw, UUID userId) {
        ProfilePlanDefaults.Result personalized = withProfileDefaults(raw, userId);
        PlanRequest request = personalized.request();
        StartLocation start = resolveStart(request.start());
        Normalized normalized = translated(() -> normalizer.normalize(request, start));
        PlanParams params = normalized.params();

        List<EventSearchResultDto> found = events.search(filter(params));
        // Zastępstwo "najbliższy inny dzień" z GET /api/events nie pasuje do planu na konkretne okno -
        // używamy go tylko w komunikacie przy pustym planie.
        List<EventDto> candidates = found.stream().filter(r -> !r.fallback()).map(EventSearchResultDto::event).toList();
        DayPlan plan = planner.plan(candidates, params, weather(params));

        String message = plan.message();
        if (candidates.isEmpty() && !found.isEmpty()) {
            LocalDate nearest = found.getFirst().event().start().atZoneSameInstant(params.zone()).toLocalDate();
            message += " Najbliższy dzień z wydarzeniami w bazie: " + nearest + ".";
        }
        PlanResponse response = new PlanResponse(message, plan.items(), plan.planB(), plan.weather(),
                plan.stats().withTruncated(found.size() >= FETCH_LIMIT), normalized.request(),
                AdjustmentSuggester.suggest(params, plan), PlanResponse.NOTE, personalized.personalizedFor());
        return new Computed(normalized, plan, response);
    }

    /**
     * Plan dla profilu/grupy: profil połączony (te same zasady widoczności co POST /api/profiles/combined -
     * cudzy profil = 404; potrzeby zdrowotne są w profilu tylko za zgodą) scalony z żądaniem.
     * Bez profileIds/groupId - żądanie bez zmian, personalizedFor = null.
     * Endpoint jest publiczny i ignoruje wygasły token, dlatego brak użytkownika sprawdzamy tutaj (401).
     */
    private ProfilePlanDefaults.Result withProfileDefaults(PlanRequest request, UUID userId) {
        if (!request.hasProfileSelection()) {
            return new ProfilePlanDefaults.Result(request, null);
        }
        if (userId == null) {
            throw ApiException.unauthorized("LOGIN_REQUIRED",
                    "Plan dla profilu lub grupy wymaga zalogowania. Bez profileIds/groupId plan działa anonimowo.");
        }
        if (combinedProfiles == null) {
            throw new IllegalStateException("PlanService bez CombinedProfileService nie obsługuje planów dla profilu");
        }
        var profile = combinedProfiles.combine(userId,
                new CombinedProfileRequest(request.profileIds(), request.groupId()), LabelLanguage.fromParam(null));
        return ProfilePlanDefaults.apply(request, profile);
    }

    private StartLocation resolveStart(StartPoint start) {
        StartLocation coordinates = translated(() -> PlanRequestNormalizer.coordinates(start));
        if (coordinates != null || start == null || start.district() == null || start.district().isBlank()) {
            return coordinates;
        }
        DistrictResolver.Resolution resolution = districts.resolve(start.district());
        if (resolution instanceof DistrictResolver.Match match) {
            return new StartLocation(match.label(), match.lat(), match.lng());
        }
        List<String> suggestions = ((DistrictResolver.NoMatch) resolution).suggestions();
        throw ApiException.of(HttpStatus.BAD_REQUEST, "UNKNOWN_DISTRICT",
                "Nie znam dzielnicy „" + start.district() + "”."
                        + (suggestions.isEmpty() ? " Lista: GET /api/districts." : " Czy chodzi o: " + String.join(", ", suggestions) + "?"),
                Map.of("didYouMean", suggestions));
    }

    /** Wszystko, co trwa w oknie planu (także bez godziny i bez współrzędnych - do stats). */
    private static EventFilter filter(PlanParams params) {
        return new EventFilter(params.from().toOffsetDateTime(), params.to().toOffsetDateTime(),
                null, null, null, null, null, null, null, null, null, null, null, null, FETCH_LIMIT);
    }

    private WeatherInfo weather(PlanParams params) {
        try {
            return weatherProvider.forecast(params.from().toLocalDateTime(), params.to().toLocalDateTime())
                    .map(forecast -> WeatherAssessor.assess(forecast, params.from().toLocalDateTime(), params.to().toLocalDateTime()))
                    .orElse(null);
        } catch (RuntimeException e) { // pogoda nigdy nie psuje planu
            log.warn("Pogoda niedostępna, plan bez pogody: {}", e.getMessage());
            return null;
        }
    }

    private static <T> T translated(java.util.function.Supplier<T> action) {
        try {
            return action.get();
        } catch (PlanValidationException e) {
            throw ApiException.of(HttpStatus.BAD_REQUEST, e.code(), e.getMessage(), e.properties());
        }
    }
}
