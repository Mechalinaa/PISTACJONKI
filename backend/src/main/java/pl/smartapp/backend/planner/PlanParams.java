package pl.smartapp.backend.planner;

import pl.smartapp.backend.events.EventCategory;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

/**
 * Parametry planu po normalizacji (PlanRequestNormalizer): konkretne okno, rozpoznane kategorie, potrzeby jako enum.
 * Tylko z tego korzysta czysta logika plannera (EventScorer, DayPlanner).
 *
 * @param start          null = bez punktu startu (bez dojazdu do 1. punktu i bez limitu odległości)
 * @param maxDistanceKm  null = bez limitu
 * @param audienceGroups grupy audience.groups, które podnoszą ocenę (dzieci -> też rodziny)
 */
public record PlanParams(
        StartLocation start,
        ZonedDateTime from,
        ZonedDateTime to,
        BigDecimal budget,
        List<Interest> interests,
        Set<Need> needs,
        Double maxDistanceKm,
        Set<String> excludedIds,
        List<String> lang,
        List<String> audienceGroups,
        boolean indoorOnly,
        int maxEvents
) {

    static final int BUFFER_MIN = 10;
    static final int LONGER_BUFFER_MIN = 15;

    /**
     * Zainteresowanie z żądania: kategoria (muzyka, koncert -> MUZYKA) albo samo słowo kluczowe.
     * keyword = forma znormalizowana do porównań z tytułem i tagami; label = to, co podał użytkownik.
     */
    public record Interest(String label, EventCategory category, String keyword) {
    }

    public ZoneId zone() {
        return from.getZone();
    }

    public boolean slowWalking() {
        return needs.stream().anyMatch(Need::slowWalking);
    }

    /** Bufor przed każdym wydarzeniem (przyjść chwilę wcześniej): 10 min, 15 przy wózku lub lasce. */
    public int bufferMinutes() {
        return needs.stream().anyMatch(Need::longerBuffer) ? LONGER_BUFFER_MIN : BUFFER_MIN;
    }

    /** Osoba o coś prosiła (zainteresowania, grupa, język, dzieci) - wtedy wydarzenie "o niczym" jest mniej warte. */
    public boolean hasPreferences() {
        return !interests.isEmpty() || !audienceGroups.isEmpty() || !lang.isEmpty() || needs.contains(Need.FAMILY);
    }

    public PlanParams withIndoorOnly(boolean value) {
        return new PlanParams(start, from, to, budget, interests, needs, maxDistanceKm, excludedIds, lang,
                audienceGroups, value, maxEvents);
    }
}
