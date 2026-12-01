package pl.smartapp.backend.planner;

import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.TravelItem;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dane dla client toola showPlanOnMap (frontend): punkt startu, przystanki w kolejności i odcinki dojazdu.
 * Powstaje wyłącznie z odpowiedzi planu - tych samych współrzędnych i linków.
 *
 * @param start               null = plan bez punktu startu
 * @param rainVariantEventIds wydarzenia wariantu pod dachem (Plan B) - front może je pokazać innym kolorem
 */
public record MapPayload(MapPoint start, List<MapStop> stops, List<MapLeg> legs, List<String> rainVariantEventIds) {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    public record MapPoint(String label, double lat, double lng) {
    }

    /** order od 1; start/end jako "HH:mm" (do etykiety na mapie). */
    public record MapStop(int order, String eventId, String title, String start, String end, Double lat, Double lng,
                          String url) {
    }

    /** fromOrder 0 = punkt startu. minutes to szacunek. */
    public record MapLeg(int fromOrder, int toOrder, String mode, int minutes, String mapsUrl) {
    }

    public static MapPayload from(PlanResponse plan) {
        PlanRequest.StartPoint s = plan.request() == null ? null : plan.request().start();
        MapPoint start = s == null || s.lat() == null ? null : new MapPoint(s.district(), s.lat(), s.lng());

        List<MapStop> stops = new ArrayList<>();
        Map<String, Integer> orderById = new HashMap<>();
        for (PlanItem item : plan.items()) {
            if (item instanceof EventItem e) {
                int order = stops.size() + 1;
                orderById.put(e.eventId(), order);
                stops.add(new MapStop(order, e.eventId(), e.title(), HOUR.format(e.start()), HOUR.format(e.end()),
                        e.venue().lat(), e.venue().lng(), e.url()));
            }
        }
        List<MapLeg> legs = new ArrayList<>();
        for (PlanItem item : plan.items()) {
            if (item instanceof TravelItem t && orderById.containsKey(t.toEventId())) {
                int fromOrder = t.fromEventId() == null ? 0 : orderById.getOrDefault(t.fromEventId(), 0);
                legs.add(new MapLeg(fromOrder, orderById.get(t.toEventId()), t.mode().value(), t.minutes(), t.mapsUrl()));
            }
        }
        List<String> rainIds = plan.planB() == null || plan.planB().rainVariant() == null ? List.of()
                : plan.planB().rainVariant().items().stream()
                .filter(EventItem.class::isInstance).map(i -> ((EventItem) i).eventId()).toList();
        return new MapPayload(start, List.copyOf(stops), List.copyOf(legs), rainIds);
    }
}
