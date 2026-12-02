package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plan pani Krystyny jako tekst (sms i print) na PRAWDZIWYCH danych demo (GAK + Trojmiasto.pl + WBP), bez bazy.
 * Zapisuje przykłady do target/plan-text-krystyna-{sms,print}.txt - do raportu i dokumentacji.
 */
class PlanTextDemoTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T07:00:00Z"), ZoneId.of("UTC"));

    @Test
    void krystynaOruniaAfternoonAsSmsAndPrint() throws IOException {
        List<EventDto> demo = InMemoryEvents.load(InMemoryEvents.FIXTURE_DATA + "events_gak.json",
                InMemoryEvents.FIXTURE_DATA + "events_trojmiasto.json", InMemoryEvents.FIXTURE_DATA + "events_wbp.json");
        PlanService service = new PlanService(InMemoryEvents.of(demo), new DistrictResolver(new DistrictCatalog()),
                (from, to) -> Optional.empty(), CLOCK, WARSAW);
        // JSON jak z frontendu - test nie zależy od konstruktora PlanRequest.
        PlanRequest request = JsonMapper.builder().build().readValue("""
                {"start": {"district": "Orunia"}, "from": "2026-12-05T13:00:00+01:00", "to": "2026-12-05T19:00:00+01:00",
                 "needs": ["slowWalk"], "audience": "seniorzy"}""", PlanRequest.class);
        PlanResponse plan = service.plan(request);
        assertThat(plan.items()).anyMatch(EventItem.class::isInstance);

        Map<String, AccessibilityDto> access = new HashMap<>();
        demo.forEach(e -> access.put(e.id(), e.accessibility()));
        PlanTextFormatter formatter = new PlanTextFormatter(WARSAW);
        String sms = formatter.sms(plan);
        String print = formatter.print(plan, access);
        Files.writeString(Path.of("target/plan-text-krystyna-sms.txt"), sms, StandardCharsets.UTF_8);
        Files.writeString(Path.of("target/plan-text-krystyna-print.txt"), print, StandardCharsets.UTF_8);

        EventItem first = (EventItem) plan.items().stream().filter(EventItem.class::isInstance).findFirst().orElseThrow();
        assertThat(sms).startsWith("Gdańsk na dziś, sob 5.12:").contains(PlanTextFormatter.shorten(first.title(), PlanTextFormatter.SMS_TITLE_MAX))
                .endsWith("Szczegóły: " + first.url());
        assertThat(sms.length()).isLessThanOrEqualTo(PlanTextFormatter.SMS_LIMIT);
        assertThat(print).contains("Start: Orunia", "Sobota, 5 grudnia 2026, 13:00–19:00", "Źródło: " + first.url(),
                "Dostępność (wg źródła): ");
        // Bez emoji: tylko znaki z podstawowej płaszczyzny Unicode (polskie litery, strzałka, półpauza).
        assertThat(sms.codePoints()).allMatch(c -> c < 0x2190 || c == 0x2192 || c == 0x2026);
    }
}
