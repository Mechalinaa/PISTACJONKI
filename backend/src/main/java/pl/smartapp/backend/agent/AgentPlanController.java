package pl.smartapp.backend.agent;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Narzędzie agenta głosowego make_plan (server tool / webhook ElevenLabs). Publiczne, bezstanowe.
 * POST, bo parametrów jest dużo, a listy (interests, needs) wygodniej przekazać w body. Opis: docs/ELEVENLABS_AGENT.md §2.4.
 */
@RestController
@RequestMapping("/api/agent/plans")
class AgentPlanController {

    private final AgentPlanService service;

    AgentPlanController(AgentPlanService service) {
        this.service = service;
    }

    @PostMapping
    AgentPlanDtos.PlanResponse plan(@RequestBody(required = false) AgentPlanParams params) {
        return service.plan(params == null ? AgentPlanParams.empty() : params);
    }
}
