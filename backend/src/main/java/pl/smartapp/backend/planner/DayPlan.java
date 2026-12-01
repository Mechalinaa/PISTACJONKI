package pl.smartapp.backend.planner;

import pl.smartapp.backend.planner.PlanResponse.PlanB;
import pl.smartapp.backend.planner.PlanResponse.PlanStats;
import pl.smartapp.backend.weather.WeatherInfo;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Wynik czystej logiki plannera (DayPlanner). PlanService dokłada do niego znormalizowane żądanie i adjustments.
 *
 * @param scheduled wydarzenia w planie w uproszczonej formie - kontekst dla poleceń /adjust ("bez koncertu", "bliżej")
 */
public record DayPlan(
        List<PlanItem> items,
        PlanB planB,
        WeatherInfo weather,
        PlanStats stats,
        String message,
        List<ScheduledEvent> scheduled
) {

    /**
     * @param distanceKm odległość od startu w linii prostej; null = bez startu
     * @param cost       ile liczy się do budżetu (0 = darmowe); null = cena nieznana
     */
    public record ScheduledEvent(
            String eventId,
            String title,
            ZonedDateTime start,
            ZonedDateTime end,
            Double distanceKm,
            BigDecimal cost,
            Boolean indoor
    ) {
    }

    public BigDecimal totalCost() {
        return scheduled.stream().map(ScheduledEvent::cost).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
