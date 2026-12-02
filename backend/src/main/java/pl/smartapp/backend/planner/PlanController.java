package pl.smartapp.backend.planner;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;

import java.util.UUID;

/**
 * Plan dnia - publiczny, bezstanowy. Kontrakt z przykładami: docs/PLANS_API.md.
 *
 * POST /api/plans          - plan z żądania (puste body = od teraz do 22:00, bez startu)
 * POST /api/plans/adjust   - { request, command }: zmiana planu krótkim poleceniem ("bliżej", "bez wieczoru")
 * Token jest opcjonalny: potrzebny tylko, gdy żądanie ma profileIds/groupId (plan dla profilu lub grupy).
 */
@RestController
@RequestMapping("/api/plans")
class PlanController {

    private final PlanService service;

    PlanController(PlanService service) {
        this.service = service;
    }

    @PostMapping
    PlanResponse plan(@AuthenticationPrincipal Jwt jwt,
                      @Valid @RequestBody(required = false) PlanRequest request) {
        return service.plan(request, userId(jwt));
    }

    @PostMapping("/adjust")
    PlanResponse adjust(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AdjustRequest body) {
        return service.adjust(body.request(), body.command(), userId(jwt));
    }

    /** null = anonimowo (brak tokenu albo token wygasły/nieprawidłowy - na publicznym endpoincie jest ignorowany). */
    private static UUID userId(Jwt jwt) {
        return jwt == null ? null : CurrentUser.id(jwt);
    }
}
