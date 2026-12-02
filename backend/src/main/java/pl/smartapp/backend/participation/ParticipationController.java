package pl.smartapp.backend.participation;

import pl.smartapp.backend.events.EventLocalizer;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.participation.ParticipationService.ParticipationResult;

import java.util.List;

/**
 * „Wybieram się” i lista „Mój dzień”. Wymaga logowania (JWT z aplikacji albo token rozmowy z agentem –
 * AgentSessionAuthenticationFilter). Te same endpointy wołają frontend i narzędzia agenta.
 *
 *  POST   /api/events/{eventId}/participation  – wybieram się (ponowne dodanie nie tworzy duplikatu)
 *  DELETE /api/events/{eventId}/participation  – rezygnuję
 *  GET    /api/events/my-day                    – moje wydarzenia, po dacie i godzinie
 */
@RestController
@RequestMapping("/api/events")
class ParticipationController {

    private final ParticipationService service;
    private final EventLocalizer localizer;

    ParticipationController(ParticipationService service, EventLocalizer localizer) {
        this.service = service;
        this.localizer = localizer;
    }

    @PostMapping("/{eventId}/participation")
    ParticipationResult add(@AuthenticationPrincipal Jwt jwt, @PathVariable String eventId) {
        return service.add(CurrentUser.id(jwt), eventId);
    }

    @DeleteMapping("/{eventId}/participation")
    ParticipationResult remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String eventId) {
        return service.remove(CurrentUser.id(jwt), eventId);
    }

    @GetMapping("/my-day")
    List<EventDto> myDay(@AuthenticationPrincipal Jwt jwt) {
        return localizer.localize(service.myDay(CurrentUser.id(jwt))); // opisy w języku z Accept-Language
    }
}
