package pl.smartapp.backend.planner;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Żądanie planu dnia (POST /api/plans) - i jednocześnie jego znormalizowana kopia w odpowiedzi (pole "request").
 * Klient zmienia plan, wysyłając ten obiekt ponownie ze zmienionymi polami (planner jest bezstanowy).
 *
 * Każde pole jest opcjonalne. null w ŻĄDANIU = "nie podano" -> wartość domyślna (opis w docs/PLANS_API.md).
 * W odpowiedzi wszystkie wartości domyślne są już wpisane (np. from/to, maxDistanceKm, maxEvents).
 *
 * @param start           skąd rusza: {district} albo {lat, lng}; bez startu plan nie liczy dojazdu do 1. punktu
 * @param from            początek okna (domyślnie teraz, zaokrąglone w górę do 15 min)
 * @param to              koniec okna (domyślnie 22:00 dnia "from")
 * @param budget          suma cen w zł; 0 = tylko potwierdzone darmowe; null = bez limitu
 * @param interests       słowa po polsku: kategorie i ich synonimy (muzyka, koncert, kino) albo dowolne słowa (tagi, tytuł)
 * @param needs           wheelchair, stepFree, inductionLoop, family, stroller, slowWalk, toilet
 * @param maxDistanceKm   maks. odległość w linii prostej od startu (domyślnie 10 km, gdy jest start)
 * @param excludeEventIds wydarzenia, których nie chcemy ("bez tego koncertu")
 * @param lang            preferowane języki ISO 639-1 (pl, en, uk) - podnoszą ocenę, nie wykluczają
 * @param audience        grupa: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi - podnosi ocenę
 * @param indoorOnly      true = tylko pod dachem (polecenie "pod dachem")
 * @param maxEvents       maks. liczba wydarzeń 1-5 (domyślnie 4; polecenie "krócej" zmniejsza)
 * @param profileIds      plan dla wybranych profili (jak w POST /api/profiles/combined); wymaga logowania
 * @param groupId         plan dla grupy (wszyscy członkowie albo podzbiór z profileIds); wymaga logowania
 */
public record PlanRequest(
        @Valid StartPoint start,
        OffsetDateTime from,
        OffsetDateTime to,
        @PositiveOrZero BigDecimal budget,
        List<String> interests,
        List<String> needs,
        @Positive Double maxDistanceKm,
        List<String> excludeEventIds,
        List<String> lang,
        String audience,
        Boolean indoorOnly,
        @Min(1) @Max(PlanRequest.MAX_EVENTS) Integer maxEvents,
        @Size(max = 50) List<UUID> profileIds,
        UUID groupId
) {

    public static final int MAX_EVENTS = 5;

    /** Punkt startu: dzielnica (DistrictResolver) albo współrzędne. Współrzędne mają pierwszeństwo. */
    public record StartPoint(
            String district,
            @DecimalMin("-90") @DecimalMax("90") Double lat,
            @DecimalMin("-180") @DecimalMax("180") Double lng
    ) {
    }

    /**
     * Konstruktor bez pól profilu - plan anonimowy. Zostaje dla zgodności (agent głosowy, testy),
     * żeby dodanie profileIds/groupId nie psuło istniejących wywołań.
     */
    public PlanRequest(StartPoint start, OffsetDateTime from, OffsetDateTime to, BigDecimal budget,
                       List<String> interests, List<String> needs, Double maxDistanceKm,
                       List<String> excludeEventIds, List<String> lang, String audience,
                       Boolean indoorOnly, Integer maxEvents) {
        this(start, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang, audience,
                indoorOnly, maxEvents, null, null);
    }

    public static PlanRequest empty() {
        return new PlanRequest(null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** true = żądanie dotyczy profilu/grupy (wymaga zalogowanego użytkownika). */
    public boolean hasProfileSelection() {
        return (profileIds != null && !profileIds.isEmpty()) || groupId != null;
    }

    // ---- kopie z jedną zmianą (polecenia /adjust) ----

    public PlanRequest withFrom(OffsetDateTime value) {
        return new PlanRequest(start, value, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withTo(OffsetDateTime value) {
        return new PlanRequest(start, from, value, budget, interests, needs, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withBudget(BigDecimal value) {
        return new PlanRequest(start, from, to, value, interests, needs, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withMaxDistanceKm(Double value) {
        return new PlanRequest(start, from, to, budget, interests, needs, value, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withExcludeEventIds(List<String> value) {
        return new PlanRequest(start, from, to, budget, interests, needs, maxDistanceKm, value, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withIndoorOnly(Boolean value) {
        return new PlanRequest(start, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang,
                audience, value, maxEvents, profileIds, groupId);
    }

    public PlanRequest withMaxEvents(Integer value) {
        return new PlanRequest(start, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, value, profileIds, groupId);
    }

    public PlanRequest withNeeds(List<String> value) {
        return new PlanRequest(start, from, to, budget, interests, value, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withLang(List<String> value) {
        return new PlanRequest(start, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, value,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withAudience(String value) {
        return new PlanRequest(start, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang,
                value, indoorOnly, maxEvents, profileIds, groupId);
    }

    public PlanRequest withInterests(List<String> value) {
        return new PlanRequest(start, from, to, budget, value, needs, maxDistanceKm, excludeEventIds, lang,
                audience, indoorOnly, maxEvents, profileIds, groupId);
    }
}
