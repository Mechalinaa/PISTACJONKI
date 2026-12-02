package pl.smartapp.backend.transit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.ItemDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.ItemInput;
import pl.smartapp.backend.dayplans.DayPlanDtos.UpdateRequest;
import pl.smartapp.backend.dayplans.DayPlanItem;
import pl.smartapp.backend.dayplans.DayPlanService;
import pl.smartapp.backend.transit.PlaceResolver.PlaceInput;
import pl.smartapp.backend.transit.TransitModels.ChainLeg;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.LegStatus;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * „Jadę komunikacją miejską” w zapisanym planie dnia zalogowanego użytkownika (UI i agent - ten sam mechanizm).
 *
 * Bierze punkty EVENT planu (w kolejności), liczy łańcuch dojazdów (TransitService.chain) i zapisuje plan
 * przez DayPlanService.update - z tą samą walidacją co edycja z UI. Dojazdy to punkty TRANSIT
 * (odjazd–przyjazd, trasa w polu route). Poprzednie punkty TRANSIT są zastępowane.
 * Dojazd LATE / NO_ROUTE nie trafia do planu (nachodziłby na poprzedni punkt) - zostaje ostrzeżeniem.
 */
@Service
public class DayPlanTransitService {

    /** Plan po zmianie i wynik łańcucha (ostrzeżenia). */
    public record Applied(DayPlanDto plan, ChainResult chain, int addedLegs) {
    }

    private final DayPlanService dayPlans;
    private final TransitService transit;
    private final JsonMapper jsonMapper;

    DayPlanTransitService(DayPlanService dayPlans, TransitService transit, JsonMapper jsonMapper) {
        this.dayPlans = dayPlans;
        this.transit = transit;
        this.jsonMapper = jsonMapper;
    }

    public DayPlanDto planFor(UUID userId, LocalDate date) {
        return dayPlans.findForDate(userId, date).orElseThrow(() -> ApiException.of(HttpStatus.NOT_FOUND,
                "DAY_PLAN_NOT_FOUND", "Brak planu na " + date + " – najpierw ułóż plan dnia."));
    }

    public Applied apply(UUID userId, UUID planId, PlaceInput origin, Integer bufferMinutes) {
        DayPlanDto plan = dayPlans.get(userId, planId);
        List<ItemDto> base = plan.items().stream().filter(i -> i.type() != DayPlanItem.Type.TRANSIT).toList();
        List<TransitService.StopInput> stops = new ArrayList<>();
        for (int i = 0; i < base.size(); i++) {
            ItemDto item = base.get(i);
            if (item.type() != DayPlanItem.Type.EVENT || item.eventId() == null) {
                continue;
            }
            LocalTime availableFrom = i > 0 ? base.get(i - 1).endTime() : null;
            stops.add(new TransitService.StopInput(item.eventId(), item.title(), null, null, null,
                    item.startTime(), item.endTime(), availableFrom));
        }
        if (stops.isEmpty()) {
            throw ApiException.badRequest("STOPS_REQUIRED", "W planie nie ma wydarzeń, do których można dojechać.");
        }
        ChainResult chain = transit.chain(origin, plan.date(), List.of(), stops, bufferMinutes, null);
        List<ItemInput> items = new ArrayList<>(base.stream().map(DayPlanTransitService::input).toList());
        int added = 0;
        for (ChainLeg leg : chain.legs()) {
            if (leg.status() == LegStatus.OK && leg.route() != null) {
                items.add(transitItem(leg));
                added++;
            }
        }
        items.sort(Comparator.comparing(ItemInput::startTime)
                .thenComparing(i -> i.type() == DayPlanItem.Type.TRANSIT ? 0 : 1));
        DayPlanDto updated = dayPlans.update(userId, planId, new UpdateRequest(null, null, null, items));
        return new Applied(updated, chain, added);
    }

    /** Wyłączenie „Jadę komunikacją”: usuwa punkty TRANSIT, reszta planu bez zmian. */
    public DayPlanDto clear(UUID userId, UUID planId) {
        DayPlanDto plan = dayPlans.get(userId, planId);
        List<ItemInput> items = plan.items().stream().filter(i -> i.type() != DayPlanItem.Type.TRANSIT)
                .map(DayPlanTransitService::input).toList();
        return dayPlans.update(userId, planId, new UpdateRequest(null, null, null, items));
    }

    private ItemInput transitItem(ChainLeg leg) {
        TransitItinerary it = leg.route().itinerary();
        LocalTime start = it.departure().toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        LocalTime end = it.arrival().toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        if (!end.isAfter(start)) {
            end = start.plusMinutes(1);
        }
        String title = "Dojazd: " + it.summary();
        String location = leg.route().from().label() + " → " + leg.route().to().label();
        String description = TransitTexts.steps(it);
        if (description.length() > 1000) {
            description = description.substring(0, 997) + "…";
        }
        return new ItemInput(DayPlanItem.Type.TRANSIT, null, truncate(title, 200), description, start, end,
                truncate(location, 300), null, null, it.durationMin(), null, jsonMapper.writeValueAsString(leg.route()));
    }

    private static ItemInput input(ItemDto i) {
        return new ItemInput(i.type(), i.eventId(), i.title(), i.description(), i.startTime(), i.endTime(), i.location(),
                i.address(), i.estimatedCost(), i.travelTimeMinutes(), i.url(), i.route());
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
