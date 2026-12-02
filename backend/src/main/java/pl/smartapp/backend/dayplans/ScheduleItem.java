package pl.smartapp.backend.dayplans;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * Punkt harmonogramu poza bazą: wynik DayScheduleBuilder i wejście walidacji/zapisu (także edycji z frontendu).
 *
 * @param eventId           id istniejącego wydarzenia (tylko EVENT); null dla posiłków, przerw i czasu wolnego
 * @param estimatedCost     koszt w zł; null = nieznany
 * @param travelTimeMinutes dojazd do tego punktu (szacunek plannera); null = nieznany / nie dotyczy
 */
public record ScheduleItem(
        DayPlanItem.Type type,
        String eventId,
        String title,
        String description,
        LocalTime startTime,
        LocalTime endTime,
        String location,
        String address,
        BigDecimal estimatedCost,
        Integer travelTimeMinutes,
        String url,
        String route
) {

    /** Punkt bez trasy komunikacji (wszystko poza TRANSIT). */
    public ScheduleItem(DayPlanItem.Type type, String eventId, String title, String description, LocalTime startTime,
                        LocalTime endTime, String location, String address, BigDecimal estimatedCost,
                        Integer travelTimeMinutes, String url) {
        this(type, eventId, title, description, startTime, endTime, location, address, estimatedCost,
                travelTimeMinutes, url, null);
    }

    static ScheduleItem of(DayPlanItem item) {
        return new ScheduleItem(item.getType(), item.getEventId(), item.getTitle(), item.getDescription(),
                item.getStartTime(), item.getEndTime(), item.getLocation(), item.getAddress(), item.getEstimatedCost(),
                item.getTravelTimeMinutes(), item.getUrl(), item.getRoute());
    }
}
