package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.districts.DistrictCatalog;
import pl.smartapp.backend.districts.DistrictResolver;
import pl.smartapp.backend.events.DedupedEvents;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanRequest.StartPoint;
import pl.smartapp.backend.weather.Forecast;
import pl.smartapp.backend.weather.HourlyWeather;
import pl.smartapp.backend.weather.WeatherProvider;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Eksploracja (nie commitujemy): plany 4 person na kopii aktualnych danych, wynik do target/diagnosis.txt. */
class PersonaDiagnosisTest {

    static final String DIR = "src/test/resources/fixtures/data-2026-12-02/";
    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T06:00:00Z"), ZoneId.of("UTC"));

    @Test
    void diagnose() throws Exception {
        List<EventDto> all = InMemoryEvents.load(DIR + "events_gak.json", DIR + "events_trojmiasto.json", DIR + "events_wbp.json");
        List<EventDto> data = DedupedEvents.withoutDuplicates(all);
        Map<String, EventDto> byId = all.stream().collect(Collectors.toMap(EventDto::id, Function.identity(), (a, b) -> a));
        StringBuilder out = new StringBuilder("dane: " + all.size() + " wydarzeń, bez duplikatów " + data.size() + "\n");

        record Case(String label, PlanRequest request, boolean rain) {
        }
        List<Case> cases = new ArrayList<>();
        for (String[] d : new String[][]{{"2026-12-02", "śr", "10", "18"}, {"2026-12-03", "czw", "13", "19"}, {"2026-12-05", "sob", "10", "18"}, {"2026-12-06", "nd", "12", "18"}}) {
            cases.add(new Case("Krystyna " + d[1], req("Orunia", d[0], d[2], d[3], BigDecimal.valueOf(20), List.of(),
                    List.of("slowWalk"), List.of(), "seniorzy"), d[1].equals("sob")));
        }
        for (String[] d : new String[][]{{"2026-12-03", "czw", "17"}, {"2026-12-05", "sob", "12"}, {"2026-12-06", "nd", "12"}}) {
            PlanRequest r = req("Wrzeszcz", d[0], d[2], "24", BigDecimal.ZERO, List.of("muzyka", "koncert", "film"),
                    List.of(), List.of(), null);
            cases.add(new Case("Kuba " + d[1], r, d[1].equals("sob")));
        }
        for (String[] d : new String[][]{{"2026-12-05", "sob", "10", "19"}, {"2026-12-06", "nd", "10", "18"}, {"2026-12-02", "śr", "15", "19"}}) {
            cases.add(new Case("Nowakowie " + d[1], req("Morena", d[0], d[2], d[3], null, List.of(),
                    List.of("family", "stroller"), List.of(), "dzieci"), d[1].equals("sob")));
        }
        for (String[] d : new String[][]{{"2026-12-03", "czw", "15", "21"}, {"2026-12-05", "sob", "11", "20"}, {"2026-12-06", "nd", "12", "20"}}) {
            cases.add(new Case("Olena " + d[1], req("Przymorze", d[0], d[2], d[3], null, List.of("spotkanie", "warsztaty"),
                    List.of(), List.of("uk", "en"), null), d[1].equals("sob")));
        }

        for (Case c : cases) {
            WeatherProvider weather = c.rain() ? PersonaDiagnosisTest::rain : (f, t) -> Optional.empty();
            PlanService service = new PlanService(InMemoryEvents.of(data), new DistrictResolver(new DistrictCatalog()),
                    weather, CLOCK, WARSAW);
            PlanResponse plan = service.plan(c.request());
            out.append("\n=== ").append(c.label()).append(c.rain() ? " (deszcz)" : "").append(" ===\n");
            out.append(plan.message()).append("\n");
            for (PlanItem item : plan.items()) {
                if (item instanceof EventItem e) {
                    out.append(describe(e, byId.get(e.eventId())));
                }
            }
            for (PlanResponse.Replacement rep : plan.planB().replacements()) {
                for (PlanResponse.Alternative a : rep.alternatives()) {
                    EventDto ev = byId.get(a.eventId());
                    out.append("   B[").append(rep.forEventId()).append("] ").append(a.start().toLocalTime()).append(" ")
                            .append(a.title()).append(" {").append(a.eventId()).append(groups(ev)).append("}\n");
                }
            }
            if (plan.planB().rainVariant() != null) {
                out.append("   DESZCZ: ").append(plan.planB().rainVariant().reason()).append("\n");
                for (PlanItem item : plan.planB().rainVariant().items()) {
                    if (item instanceof EventItem e) {
                        out.append("   ").append(describe(e, byId.get(e.eventId())));
                    }
                }
            }
            out.append("   stats: ").append(plan.stats()).append("\n");
        }
        Files.writeString(Path.of("target/diagnosis-" + System.getProperty("diag.label", "x") + ".txt"), out);
    }

    private static String describe(EventItem e, EventDto ev) {
        return " - " + e.start().toLocalTime() + "–" + e.end().toLocalTime() + (e.flexible() ? " [flex]" : "") + " " + e.title()
                + " {" + e.eventId() + groups(ev) + ", " + e.category() + ", " + e.venue().name() + ", " + e.price().text() + "}\n"
                + "     why: " + e.why() + "\n" + (e.warnings().isEmpty() ? "" : "     warn: " + e.warnings() + "\n");
    }

    private static String groups(EventDto ev) {
        if (ev == null || ev.audience() == null) {
            return "";
        }
        List<String> tags = ev.tags().stream().filter(t -> t.startsWith("audience:") || t.startsWith("wiek:")).toList();
        return " g=" + ev.audience().groups() + (ev.audience().ageMin() == null ? "" : " age>=" + ev.audience().ageMin())
                + (tags.isEmpty() ? "" : " " + tags) + (ev.languages().isEmpty() ? "" : " lang=" + ev.languages());
    }

    private static PlanRequest req(String district, String day, String from, String to, BigDecimal budget,
                                   List<String> interests, List<String> needs, List<String> lang, String audience) {
        OffsetDateTime f = OffsetDateTime.parse(day + "T" + from + ":00:00+01:00");
        OffsetDateTime t = to.equals("24") ? OffsetDateTime.parse(day + "T00:00:00+01:00").plusDays(1)
                : OffsetDateTime.parse(day + "T" + to + ":00:00+01:00");
        return new PlanRequest(new StartPoint(district, null, null), f, t, budget, interests, needs, null, null,
                lang, audience, null, null);
    }

    private static Optional<Forecast> rain(LocalDateTime from, LocalDateTime to) {
        List<HourlyWeather> hours = new ArrayList<>();
        for (LocalDateTime t = from.withMinute(0); t.isBefore(to); t = t.plusHours(1)) {
            hours.add(new HourlyWeather(t, 80, 1.2, 5.0));
        }
        return Optional.of(new Forecast(hours, "https://api.open-meteo.com/v1/forecast?stub"));
    }
}
