package pl.smartapp.backend.agent;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;

/**
 * Narzędzia agenta dla zalogowanego rozmówcy (webhooki z nagłówkiem X-Agent-Session = token rozmowy).
 * Opis i definicje narzędzi: docs/ELEVENLABS_AGENT.md §11.
 *
 *  GET  /api/agent/me/preferences         – get_user_preferences
 *  POST /api/agent/day-plans/generate     – generate_day_plan (propozycja = DRAFT, nie zaakceptowany plan)
 *  POST /api/agent/day-plans              – save_day_plan {planId} (akceptacja po zgodzie rozmówcy)
 *  GET  /api/agent/day-plans?date=...     – get_day_plan
 * „Wybieram się” agent woła bezpośrednio na POST/DELETE /api/events/{eventId}/participation (ten sam endpoint co UI).
 */
@RestController
class AgentDayPlanController {

    private final AgentDayPlanService service;

    AgentDayPlanController(AgentDayPlanService service) {
        this.service = service;
    }

    record SaveRequest(String planId) {
    }

    @GetMapping("/api/agent/me/preferences")
    AgentDayPlanService.Preferences preferences(@AuthenticationPrincipal Jwt jwt) {
        return service.preferences(CurrentUser.id(jwt));
    }

    @PostMapping("/api/agent/day-plans/generate")
    AgentDayPlanService.GenerateResponse generate(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestBody(required = false) AgentDayPlanParams params) {
        AgentDayPlanParams body = params != null ? params : new AgentDayPlanParams(null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
        return service.generate(CurrentUser.id(jwt), body);
    }

    @PostMapping("/api/agent/day-plans")
    AgentDayPlanService.SaveResponse save(@AuthenticationPrincipal Jwt jwt, @RequestBody(required = false) SaveRequest request) {
        return service.save(CurrentUser.id(jwt), request == null ? null : request.planId());
    }

    @GetMapping("/api/agent/day-plans")
    AgentDayPlanService.GetResponse get(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String date) {
        return service.get(CurrentUser.id(jwt), date);
    }
}
