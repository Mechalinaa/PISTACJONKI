package pl.smartapp.backend.planner;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plan dnia - publiczny, bezstanowy. Kontrakt z przykładami: docs/PLANS_API.md.
 *
 * POST /api/plans          - plan z żądania (puste body = od teraz do 22:00, bez startu)
 * POST /api/plans/adjust   - { request, command }: zmiana planu krótkim poleceniem ("bliżej", "bez wieczoru")
 */
@RestController
@RequestMapping("/api/plans")
class PlanController {

    private final PlanService service;

    PlanController(PlanService service) {
        this.service = service;
    }

    @PostMapping
    PlanResponse plan(@Valid @RequestBody(required = false) PlanRequest request) {
        return service.plan(request);
    }

    @PostMapping("/adjust")
    PlanResponse adjust(@Valid @RequestBody AdjustRequest body) {
        return service.adjust(body.request(), body.command());
    }
}
