package pl.smartapp.backend.transit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.transit.PlaceResolver.PlaceInput;
import pl.smartapp.backend.transit.TransitService.StopInput;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.RouteResult;
import pl.smartapp.backend.transit.TransitModels.TransitStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Komunikacja miejska (OTP + GTFS ZTM Gdańsk). Kontrakt: docs/TRANSIT_API.md.
 *
 *  GET    /api/transit/status                 – czy planer działa i jaki zakres dat ma rozkład (publiczny)
 *  POST   /api/transit/routes                 – trasa A -> B z wariantami, arrive-by (publiczny, bezstanowy)
 *  POST   /api/transit/chain                  – dojazdy do kolejnych wydarzeń z ostrzeżeniami (publiczny; plan gościa)
 *  POST   /api/day-plans/{id}/transit         – „Jadę komunikacją” w zapisanym planie (🔒, dopisuje punkty TRANSIT)
 *  DELETE /api/day-plans/{id}/transit         – wyłączenie: usuwa punkty TRANSIT (🔒)
 */
@RestController
class TransitController {

    record RouteRequest(@NotNull PlaceInput from, @NotNull PlaceInput to, LocalDate date, LocalTime time,
                        Boolean arriveBy, @Min(1) @Max(6) Integer count) {
    }

    record ChainRequest(@NotNull PlaceInput origin, @NotNull LocalDate date, @Size(max = 12) List<String> eventIds,
                        @Size(max = 12) List<@Valid StopInput> stops,
                        @Min(0) @Max(60) Integer bufferMinutes, LocalTime departAfter) {
    }

    record PlanTransitRequest(@NotNull PlaceInput origin, @Min(0) @Max(60) Integer bufferMinutes) {
    }

    private final TransitService transit;
    private final DayPlanTransitService dayPlanTransit;

    TransitController(TransitService transit, DayPlanTransitService dayPlanTransit) {
        this.transit = transit;
        this.dayPlanTransit = dayPlanTransit;
    }

    @GetMapping("/api/transit/status")
    ResponseEntity<TransitStatus> status() {
        TransitStatus status = transit.status();
        return ResponseEntity.status(status.available() ? 200 : 503).body(status);
    }

    @PostMapping("/api/transit/routes")
    RouteResult route(@Valid @RequestBody RouteRequest request) {
        return transit.route(request.from(), request.to(), request.date(), request.time(), Boolean.TRUE.equals(request.arriveBy()),
                request.count() == null ? 3 : request.count());
    }

    @PostMapping("/api/transit/chain")
    ChainResult chain(@Valid @RequestBody ChainRequest request) {
        return transit.chain(request.origin(), request.date(), request.eventIds(), request.stops(),
                request.bufferMinutes(), request.departAfter());
    }

    @PostMapping("/api/day-plans/{id}/transit")
    DayPlanTransitService.Applied applyToPlan(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                              @Valid @RequestBody PlanTransitRequest request) {
        return dayPlanTransit.apply(CurrentUser.id(jwt), id, request.origin(), request.bufferMinutes());
    }

    @DeleteMapping("/api/day-plans/{id}/transit")
    DayPlanDto clearFromPlan(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return dayPlanTransit.clear(CurrentUser.id(jwt), id);
    }
}
