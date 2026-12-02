package pl.smartapp.backend.dayplans;

import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.UpdateRequest;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Plany dnia zalogowanego użytkownika (zakładka „Zaplanuj”). Generowanie i akceptacja przez agenta:
 * /api/agent/day-plans (AgentDayPlanController). Kontrakt: docs/DAY_PLANS_API.md.
 *
 *  GET    /api/day-plans?date=YYYY-MM-DD – plan na dzień (zaakceptowany, inaczej najnowsza propozycja), 404 = brak
 *  GET    /api/day-plans/{id}
 *  PUT    /api/day-plans/{id}            – edycja (lista punktów + opcjonalnie status ACCEPTED)
 *  DELETE /api/day-plans/{id}
 */
@RestController
@RequestMapping("/api/day-plans")
class DayPlanController {

    private final DayPlanService service;

    DayPlanController(DayPlanService service) {
        this.service = service;
    }

    @GetMapping
    DayPlanDto forDate(@AuthenticationPrincipal Jwt jwt,
                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.forDate(CurrentUser.id(jwt), date);
    }

    @GetMapping("/{id}")
    DayPlanDto get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(CurrentUser.id(jwt), id);
    }

    @PutMapping("/{id}")
    DayPlanDto update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateRequest request) {
        return service.update(CurrentUser.id(jwt), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(CurrentUser.id(jwt), id);
    }
}
