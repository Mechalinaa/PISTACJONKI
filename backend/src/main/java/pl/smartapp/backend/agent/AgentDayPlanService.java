package pl.smartapp.backend.agent;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.ItemDto;
import pl.smartapp.backend.dayplans.DayPlanItem;
import pl.smartapp.backend.dayplans.DayPlanService;
import pl.smartapp.backend.dayplans.DayScheduleBuilder;
import pl.smartapp.backend.dayplans.ScheduleItem;
import pl.smartapp.backend.labels.LabelLanguage;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanResponse;
import pl.smartapp.backend.profiles.CombinedProfileService;
import pl.smartapp.backend.profiles.ProfileService;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto;
import pl.smartapp.backend.profiles.dto.CombinedProfileRequest;
import pl.smartapp.backend.profiles.dto.ProfileDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Narzędzia agenta dla zalogowanego użytkownika: preferencje, generowanie, akceptacja i odczyt planu dnia.
 *
 * Podział odpowiedzialności (hybryda):
 *  - agent prowadzi rozmowę i zbiera parametry,
 *  - planner (PlanService, ten sam co make_plan i POST /api/plans) wybiera i układa prawdziwe wydarzenia,
 *  - DayScheduleBuilder dokłada posiłki, DayPlanService waliduje i zapisuje propozycję jako DRAFT,
 *  - agent czyta gotowe zdanie spoken i pyta o akceptację; save_day_plan zmienia DRAFT w ACCEPTED.
 * userId zawsze z tokenu rozmowy (AgentSessionAuthenticationFilter) – nigdy z parametrów od modelu.
 */
@Service
class AgentDayPlanService {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    static final String NOTE_DRAFT = "Plan NIE jest jeszcze zapisany. Przeczytaj spoken i zapytaj, czy zapisać. "
            + "Dopiero po wyraźnej zgodzie (np. „tak, zapisz”, „akceptuję”) wywołaj save_day_plan z planId. "
            + "Zmiana planu: wywołaj generate_day_plan z planId i nowymi parametrami albo command. "
            + "Nie dopowiadaj lokali, cen ani godzin spoza odpowiedzi – posiłki nie mają wskazanego lokalu ani ceny.";

    private final AgentPlanService planService;
    private final DayPlanService dayPlans;
    private final ProfileService profiles;
    private final CombinedProfileService combinedProfiles;
    private final AgentQueryParser parser;
    private final JsonMapper jsonMapper;

    AgentDayPlanService(AgentPlanService planService, DayPlanService dayPlans, ProfileService profiles,
                        CombinedProfileService combinedProfiles, AgentQueryParser parser, JsonMapper jsonMapper) {
        this.planService = planService;
        this.dayPlans = dayPlans;
        this.profiles = profiles;
        this.combinedProfiles = combinedProfiles;
        this.parser = parser;
        this.jsonMapper = jsonMapper;
    }

    // ================================================================ get_user_preferences

    /**
     * Zapisane preferencje (profil własny). Potrzeby zdrowotne celowo NIE trafiają do modelu –
     * podajemy tylko ich liczbę; generate_day_plan i tak uwzględnia je po stronie backendu.
     */
    record Preferences(String displayName, List<String> interests, List<String> languages, BigDecimal maxBudget,
                       int savedNeedsCount, String spoken, String note) {
    }

    Preferences preferences(UUID userId) {
        ProfileDto self = profiles.getOwn(userId);
        CombinedProfileDto combined = combinedProfiles.combine(userId,
                new CombinedProfileRequest(List.of(self.id()), null), LabelLanguage.fromParam(null));
        List<String> interests = combined.interests().all().stream().map(CombinedProfileDto.LabelCount::name).toList();
        List<String> spoken = new ArrayList<>();
        spoken.add(interests.isEmpty() ? "Brak zapisanych zainteresowań."
                : "Zapisane zainteresowania: " + String.join(", ", interests) + ".");
        if (self.maxBudget() != null) {
            spoken.add("Zapisany budżet: do " + self.maxBudget().stripTrailingZeros().toPlainString() + " zł.");
        }
        if (!combined.needs().isEmpty()) {
            spoken.add("Plan uwzględni też zapisane potrzeby (szczegółów nie podajemy w rozmowie).");
        }
        return new Preferences(self.displayName(), interests, self.languages(), self.maxBudget(), combined.needs().size(),
                String.join(" ", spoken),
                "Nie pytaj ponownie o to, co tu jest. Zainteresowania i budżet generate_day_plan bierze z profilu sam, "
                        + "jeśli ich nie podasz; podaj je tylko, gdy rozmówca chce czegoś innego niż zwykle.");
    }

    // ================================================================ generate_day_plan

    record ItemView(int order, String type, String time, String title, String place, String cost, String travel,
                    String eventId, String url) {
    }

    record GenerateResponse(String planId, String status, String date, String day, String from, String to,
                            String spoken, List<ItemView> items, String totalCost, BigDecimal budget, String weather,
                            List<String> adjustments, List<String> didYouMean, String note) {
    }

    GenerateResponse generate(UUID userId, AgentDayPlanParams params) {
        ProfileDto self = profiles.getOwn(userId);
        AgentPlanParams merged = merge(userId, params);
        AgentPlanService.Computed computed = planService.computeForProfile(merged, userId, self.id());
        AgentPlanDtos.PlanResponse formatted = computed.formatted();
        PlanResponse raw = computed.raw();
        if (raw == null) { // nieznana dzielnica - agent dopytuje
            return new GenerateResponse(null, null, null, null, null, null, formatted.spoken(), List.of(), null, null,
                    null, List.of(), formatted.didYouMean(), formatted.note());
        }

        ZoneId zone = parser.zone();
        ZonedDateTime from = raw.request().from().atZoneSameInstant(zone);
        ZonedDateTime to = raw.request().to().atZoneSameInstant(zone);
        LocalDate date = from.toLocalDate();
        boolean hasEvents = raw.items().stream().anyMatch(EventItem.class::isInstance);
        if (!hasEvents) {
            // Bez prawdziwych wydarzeń nie układamy „dnia z samych posiłków” – agent czyta, co poluzować.
            return new GenerateResponse(null, null, date.toString(), day(date), HOUR.format(from), endText(from, to),
                    formatted.spoken(), List.of(), null, raw.request().budget(), formatted.weather(),
                    formatted.adjustments(), List.of(), "Nie ma planu do zapisania. Zaproponuj poluzowanie jednego warunku.");
        }

        List<ScheduleItem> schedule = DayScheduleBuilder.build(raw.items(), from, to, zone);
        LocalTime start = from.toLocalTime().withSecond(0).withNano(0);
        LocalTime end = to.toLocalDate().isAfter(date) ? LocalTime.of(23, 59) : to.toLocalTime();
        String summary = summary(params.notes(), formatted.weather());
        DayPlanDto saved = dayPlans.saveDraft(userId, date, start, end, schedule, summary, formatted.nextParams());

        List<ItemView> items = saved.items().stream().map(AgentDayPlanService::view).toList();
        String totalCost = costText(saved.totalEstimatedCost(), saved.costIncomplete());
        return new GenerateResponse(saved.id().toString(), saved.status().name(), date.toString(), day(date),
                HOUR.format(saved.startTime()), HOUR.format(saved.endTime()), spoken(saved, totalCost), items, totalCost,
                saved.budget(), formatted.weather(), formatted.adjustments(), List.of(), NOTE_DRAFT);
    }

    /**
     * Przy planId: parametry zapisanego planu + pola podane teraz (te wygrywają). Bez planId: tylko pola z wywołania.
     * Zapisane liczby i wartości logiczne zamieniamy na tekst, bo AgentPlanParams przyjmuje tekst (jak od modelu).
     */
    private AgentPlanParams merge(UUID userId, AgentDayPlanParams params) {
        ObjectNode base = jsonMapper.createObjectNode();
        if (params.planId() != null && !params.planId().isBlank()) {
            UUID planId;
            try {
                planId = UUID.fromString(params.planId().strip());
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("INVALID_PARAMETER", "planId musi być identyfikatorem z pola planId poprzedniej odpowiedzi.");
            }
            dayPlans.requestParams(userId, planId).ifPresent(json -> {
                JsonNode stored = jsonMapper.readTree(json);
                for (Map.Entry<String, JsonNode> entry : stored.properties()) {
                    JsonNode value = entry.getValue();
                    if (value != null && !value.isNull()) {
                        base.put(entry.getKey(), value.isTextual() ? value.asString() : value.toString());
                    }
                }
            });
        }
        ObjectNode overrides = jsonMapper.valueToTree(params);
        overrides.remove("planId");
        overrides.remove("notes");
        Iterator<Map.Entry<String, JsonNode>> fields = overrides.properties().iterator();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (entry.getValue() != null && !entry.getValue().isNull()) {
                base.set(entry.getKey(), entry.getValue());
            }
        }
        return jsonMapper.treeToValue(base, AgentPlanParams.class);
    }

    // ================================================================ save_day_plan / get_day_plan

    record SaveResponse(String planId, String status, String date, String message) {
    }

    SaveResponse save(UUID userId, String planId) {
        if (planId == null || planId.isBlank()) {
            throw ApiException.badRequest("INVALID_PARAMETER", "Podaj planId z odpowiedzi generate_day_plan.");
        }
        UUID id;
        try {
            id = UUID.fromString(planId.strip());
        } catch (IllegalArgumentException e) {
            throw ApiException.of(HttpStatus.NOT_FOUND, "DAY_PLAN_NOT_FOUND", "Nie ma takiego planu – wygeneruj go ponownie.");
        }
        DayPlanDto saved = dayPlans.accept(userId, id);
        return new SaveResponse(saved.id().toString(), saved.status().name(), saved.date().toString(),
                "Zapisano plan na " + day(saved.date()) + ". Jest w zakładce Zaplanuj w aplikacji.");
    }

    record GetResponse(boolean found, String planId, String status, String date, String from, String to, String spoken,
                       List<ItemView> items, String totalCost, String note) {
    }

    GetResponse get(UUID userId, String dateParam) {
        LocalDate date = parser.parseDate(dateParam, parser.today());
        Optional<DayPlanDto> plan = dayPlans.findForDate(userId, date);
        if (plan.isEmpty()) {
            return new GetResponse(false, null, null, date.toString(), null, null,
                    "Nie ma zapisanego planu na " + day(date) + ".", List.of(), null,
                    "Możesz zaproponować ułożenie planu (generate_day_plan).");
        }
        DayPlanDto p = plan.get();
        String totalCost = costText(p.totalEstimatedCost(), p.costIncomplete());
        String status = p.status().name();
        return new GetResponse(true, p.id().toString(), status, p.date().toString(), HOUR.format(p.startTime()),
                HOUR.format(p.endTime()), spoken(p, totalCost), p.items().stream().map(AgentDayPlanService::view).toList(),
                totalCost, "DRAFT".equals(status)
                        ? "To niezaakceptowana propozycja – zapisz ją (save_day_plan) dopiero po zgodzie rozmówcy."
                        : "Zmiana planu: generate_day_plan z planId i nowymi parametrami albo command, potem akceptacja.");
    }

    // ================================================================ teksty

    private static ItemView view(ItemDto item) {
        String cost = item.estimatedCost() == null
                ? (item.type() == DayPlanItem.Type.EVENT ? "brak danych o cenie" : null)
                : (item.estimatedCost().signum() == 0 ? "bezpłatne" : money(item.estimatedCost()) + " zł");
        String travel = item.travelTimeMinutes() == null ? null : "dojazd ok. " + item.travelTimeMinutes() + " min (szacunek)";
        String place = item.location() == null ? null
                : item.location() + (item.address() == null ? "" : ", " + item.address());
        return new ItemView(item.orderIndex() + 1, item.type().name().toLowerCase(), HOUR.format(item.startTime()) + "–"
                + HOUR.format(item.endTime()), item.title(), place, cost, travel, item.eventId(), item.url());
    }

    private String spoken(DayPlanDto plan, String totalCost) {
        List<String> parts = new ArrayList<>();
        for (ItemDto item : plan.items()) {
            String text = HOUR.format(item.startTime()) + " " + (item.type() == DayPlanItem.Type.EVENT
                    ? "„" + item.title() + "”" + (item.location() == null ? "" : " (" + item.location() + ")")
                    : item.title().toLowerCase());
            parts.add(text);
        }
        String head = (plan.status().name().equals("DRAFT") ? "Propozycja planu na " : "Plan na ") + day(plan.date())
                + ", " + HOUR.format(plan.startTime()) + "–" + HOUR.format(plan.endTime()) + ": ";
        return head + String.join(", ", parts) + ". Szacowany koszt wydarzeń: " + totalCost
                + ". Posiłki bez wskazanego lokalu i ceny. Czasy dojazdu są szacunkowe.";
    }

    private String day(LocalDate date) {
        return new AgentEventFormatter(parser.zone(), parser.today()).dayAndDate(date);
    }

    static String costText(BigDecimal total, boolean incomplete) {
        if (total == null) {
            return incomplete ? "brak danych o cenach" : "bezpłatne";
        }
        String text = total.signum() == 0 ? "bezpłatne" : money(total) + " zł";
        return incomplete ? text + " plus wydarzenia bez podanej ceny" : text;
    }

    private static String money(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String endText(ZonedDateTime from, ZonedDateTime to) {
        return to.toLocalDate().isAfter(from.toLocalDate()) ? "24:00" : HOUR.format(to);
    }

    private static String summary(String notes, String weather) {
        List<String> parts = new ArrayList<>();
        if (notes != null && !notes.isBlank()) {
            parts.add("Z rozmowy: " + notes.strip());
        }
        if (weather != null && !weather.isBlank()) {
            parts.add(weather);
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }
}
