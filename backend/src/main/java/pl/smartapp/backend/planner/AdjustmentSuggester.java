package pl.smartapp.backend.planner;

import pl.smartapp.backend.planner.DayPlan.ScheduledEvent;
import pl.smartapp.backend.planner.PlanResponse.Adjustment;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Gotowe warianty zmiany planu do przycisków UI (i dla agenta). Tylko takie, które coś zmienią,
 * np. "Bez wieczoru" nie pojawia się, gdy plan kończy się przed 18:00.
 * Każdy command działa w POST /api/plans/adjust (AdjustCommandParser).
 */
public final class AdjustmentSuggester {

    static final double CLOSER_FROM_KM = 1.0;
    static final int LATER_MIN_WINDOW = 180;
    static final int TITLE_MAX = 40;

    private AdjustmentSuggester() {
    }

    public static List<Adjustment> suggest(PlanParams params, DayPlan plan) {
        List<ScheduledEvent> events = plan.scheduled();
        if (events.isEmpty()) {
            return List.of(); // nic do zawężania - co poluzować, mówi message
        }
        List<Adjustment> result = new ArrayList<>();
        boolean far = params.start() != null && params.maxDistanceKm() != null && params.maxDistanceKm() > CLOSER_FROM_KM
                && events.stream().anyMatch(e -> e.distanceKm() != null && e.distanceKm() > CLOSER_FROM_KM);
        if (far) {
            result.add(new Adjustment("Coś bliżej", "bliżej", null));
        }
        ZonedDateTime evening = params.from().toLocalDate().atTime(AdjustCommandParser.EVENING).atZone(params.zone());
        boolean endsInEvening = events.getLast().end().isAfter(evening);
        if (endsInEvening && params.from().plusMinutes(AdjustCommandParser.MIN_WINDOW_MIN).isBefore(evening)) {
            result.add(new Adjustment("Bez wieczoru", "bez wieczoru", null));
        }
        if (events.size() >= 2) {
            result.add(new Adjustment("Krócej", "krócej", null));
        }
        BigDecimal total = plan.totalCost();
        if (total.signum() > 0) {
            result.add(new Adjustment("Taniej", "taniej", null));
        }
        boolean notAllFree = events.stream().anyMatch(e -> e.cost() == null || e.cost().signum() > 0);
        if (notAllFree && (params.budget() == null || params.budget().signum() > 0)) {
            result.add(new Adjustment("Za darmo", "za darmo", null));
        }
        if (!params.indoorOnly() && events.stream().anyMatch(e -> !Boolean.TRUE.equals(e.indoor()))) {
            result.add(new Adjustment("Pod dachem", "pod dachem", null));
        }
        if (Duration.between(params.from(), params.to()).toMinutes() >= LATER_MIN_WINDOW) {
            result.add(new Adjustment("Później (+1 h)", "później", null));
        }
        for (ScheduledEvent event : events) {
            result.add(new Adjustment("Zamień: " + shorten(event.title()), "zamień " + event.eventId(), event.eventId()));
        }
        return List.copyOf(result);
    }

    static String shorten(String title) {
        if (title.length() <= TITLE_MAX) {
            return title;
        }
        int space = title.lastIndexOf(' ', TITLE_MAX);
        return (space > TITLE_MAX / 2 ? title.substring(0, space) : title.substring(0, TITLE_MAX)) + "…";
    }
}
