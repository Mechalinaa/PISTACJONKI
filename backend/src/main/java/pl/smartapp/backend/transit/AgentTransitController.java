package pl.smartapp.backend.transit;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.transit.PlaceResolver.PlaceInput;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.RouteResult;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Narzędzia agenta głosowego (webhooki ElevenLabs). Definicje: docs/elevenlabs/create-day-plan-tools.mjs.
 *
 *  POST /api/agent/transit/route      – get_transit_route (publiczny, nic nie zapisuje): trasa do wydarzenia / adresu
 *  POST /api/agent/day-plans/transit  – add_transit_to_my_plan (zalogowany, X-Agent-Session): dojazdy w planie dnia
 *
 * Gość dostaje dojazdy w planie przez narzędzie klienta add_transit_to_guest_plan (frontend, localStorage),
 * które woła publiczne POST /api/transit/chain. Tożsamość ustala wyłącznie token rozmowy - model nie podaje id użytkownika.
 * Błędy wracają jako 200 z polem message (agent je czyta), żeby rozmowa nie urywała się na wyjątku.
 */
@RestController
class AgentTransitController {

    record RouteParams(String from, @JsonProperty("from_lat") Double fromLat, @JsonProperty("from_lon") Double fromLon,
                       @JsonProperty("to_event_id") String toEventId, String to, String date, String time,
                       @JsonProperty("arrive_by") Boolean arriveBy) {
    }

    record PlanParams(String date, String origin, @JsonProperty("origin_lat") Double originLat,
                      @JsonProperty("origin_lon") Double originLon, @JsonProperty("buffer_minutes") Integer bufferMinutes) {
    }

    record RouteReply(boolean ok, String message, RouteResult route) {
    }

    record PlanReply(boolean ok, String message, boolean allOnTime, List<String> warnings, DayPlanDto plan) {
    }

    private final TransitService transit;
    private final DayPlanTransitService dayPlanTransit;

    AgentTransitController(TransitService transit, DayPlanTransitService dayPlanTransit) {
        this.transit = transit;
        this.dayPlanTransit = dayPlanTransit;
    }

    @PostMapping("/api/agent/transit/route")
    RouteReply route(@RequestBody(required = false) RouteParams params) {
        if (params == null || (blank(params.from()) && params.fromLat() == null)) {
            return new RouteReply(false, "Zapytaj rozmówcę, skąd wyrusza (adres albo dzielnica).", null);
        }
        if (blank(params.toEventId()) && blank(params.to())) {
            return new RouteReply(false, "Ustal cel: wydarzenie z wyników search_events (event_id) albo adres.", null);
        }
        try {
            boolean arriveBy = params.arriveBy() != null ? params.arriveBy() : !blank(params.toEventId());
            RouteResult result = transit.route(
                    new PlaceInput(null, params.from(), params.fromLat(), params.fromLon(), params.from()),
                    new PlaceInput(blankToNull(params.toEventId()), params.to(), null, null, null),
                    parseDate(params.date()), parseTime(params.time()), arriveBy, 2);
            if (result.itineraries().isEmpty()) {
                return new RouteReply(false, "Nie znaleziono połączenia komunikacją z " + result.from().label() + " do "
                        + result.to().label() + " w tym czasie. Zaproponuj inną godzinę.", result);
            }
            TransitItinerary best = arriveBy ? result.itineraries().getLast() : result.itineraries().getFirst();
            return new RouteReply(true, "Trasa z " + result.from().label() + " do " + result.to().label() + ": "
                    + TransitTexts.spoken(best), result);
        } catch (ErrorResponseException e) {
            return new RouteReply(false, detail(e), null);
        }
    }

    @PostMapping("/api/agent/day-plans/transit")
    PlanReply addToPlan(@AuthenticationPrincipal Jwt jwt, @RequestBody(required = false) PlanParams params) {
        if (params == null || (blank(params.origin()) && params.originLat() == null)) {
            return new PlanReply(false, "Zapytaj rozmówcę, skąd wyrusza (adres albo dzielnica).", false, List.of(), null);
        }
        try {
            LocalDate date = parseDate(params.date());
            if (date == null) {
                return new PlanReply(false, "Podaj dzień planu (date, RRRR-MM-DD).", false, List.of(), null);
            }
            DayPlanDto plan = dayPlanTransit.planFor(CurrentUser.id(jwt), date);
            DayPlanTransitService.Applied applied = dayPlanTransit.apply(CurrentUser.id(jwt), plan.id(),
                    new PlaceInput(null, params.origin(), params.originLat(), params.originLon(), params.origin()),
                    params.bufferMinutes());
            ChainResult chain = applied.chain();
            String message = "Dodano do planu dojazdów: " + applied.addedLegs() + ". " + TransitTexts.chainSummary(chain);
            return new PlanReply(true, message, chain.allOnTime(), chain.warnings(), applied.plan());
        } catch (ErrorResponseException e) {
            return new PlanReply(false, detail(e) + " Nic nie zapisano.", false, List.of(), null);
        }
    }

    private static String detail(ErrorResponseException e) {
        String detail = e.getBody().getDetail();
        return detail == null ? "Nie udało się wyznaczyć trasy." : detail;
    }

    private static LocalDate parseDate(String value) {
        try {
            return blank(value) ? null : LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime parseTime(String value) {
        try {
            return blank(value) ? null : LocalTime.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return blank(value) ? null : value.strip();
    }
}
