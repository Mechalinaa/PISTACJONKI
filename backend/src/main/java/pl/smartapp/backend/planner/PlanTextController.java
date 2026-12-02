package pl.smartapp.backend.planner;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.events.EventNotFoundException;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.planner.PlanItem.EventItem;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * POST /api/plans/text?format=sms|print - ten sam plan co POST /api/plans, ale jako zwykły tekst (text/plain, UTF-8):
 * dla zwykłego telefonu (SMS), czytnika ekranu albo wydruku dużą czcionką. Publiczny i bezstanowy.
 * Body = PlanRequest (jak w /api/plans). Teksty: PlanTextFormatter. Kontrakt: docs/PLANS_API.md.
 */
@RestController
@RequestMapping("/api/plans")
class PlanTextController {

    static final MediaType TEXT_UTF8 = new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

    private final PlanService plans;
    private final EventQueryService events;
    private final PlanTextFormatter formatter;

    PlanTextController(PlanService plans, EventQueryService events, @Value("${app.time-zone}") ZoneId zone) {
        this.plans = plans;
        this.events = events;
        this.formatter = new PlanTextFormatter(zone);
    }

    @PostMapping("/text")
    ResponseEntity<String> text(@Valid @RequestBody(required = false) PlanRequest request,
                                @RequestParam(defaultValue = "sms") String format) {
        String mode = format.strip().toLowerCase(Locale.ROOT);
        if (!mode.equals("sms") && !mode.equals("print")) {
            throw ApiException.of(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                    "format przyjmuje: sms, print (dostałem '" + format + "').");
        }
        PlanResponse plan = plans.plan(request);
        String body = mode.equals("sms") ? formatter.sms(plan) : formatter.print(plan, accessibility(plan));
        return ResponseEntity.ok().contentType(TEXT_UTF8).body(body);
    }

    /** Dostępność wydarzeń z planu głównego - PlanItem jej nie zawiera, a wydruk ma ją pokazać (tylko z danych). */
    private Map<String, AccessibilityDto> accessibility(PlanResponse plan) {
        Map<String, AccessibilityDto> result = new HashMap<>();
        for (PlanItem item : plan.items()) {
            if (item instanceof EventItem e && !result.containsKey(e.eventId())) {
                try {
                    result.put(e.eventId(), events.getById(e.eventId()).accessibility());
                } catch (EventNotFoundException gone) {
                    result.put(e.eventId(), null); // usunięte w międzyczasie - "brak danych o dostępności"
                }
            }
        }
        return result;
    }
}
