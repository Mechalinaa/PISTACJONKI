package pl.smartapp.backend.dayplans;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.dayplans.DayPlanDtos.DayPlanDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.ItemDto;
import pl.smartapp.backend.dayplans.DayPlanDtos.ItemInput;
import pl.smartapp.backend.dayplans.DayPlanDtos.UpdateRequest;
import pl.smartapp.backend.events.EventNotFoundException;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Plany dnia użytkownika. Każda operacja dotyczy wyłącznie planów zalogowanego użytkownika (userId z JWT
 * albo z tokenu rozmowy) – cudzy plan „nie istnieje” (404), jak cudze grupy.
 *
 * Cykl życia: generowanie (agent) zapisuje propozycję jako DRAFT (poprzednie szkice z tego dnia znikają),
 * akceptacja (agent: save_day_plan, frontend: PUT ze status = ACCEPTED) zamienia ją w ACCEPTED
 * i zastępuje wcześniej zaakceptowany plan z tego dnia. Szkic NIGDY nie staje się zaakceptowany sam.
 */
@Service
public class DayPlanService {

    private final DayPlanRepository repository;
    private final EventQueryService events;
    private final JsonMapper jsonMapper;
    private final ZoneId zone;

    DayPlanService(DayPlanRepository repository, EventQueryService events, JsonMapper jsonMapper,
                   @Value("${app.time-zone:Europe/Warsaw}") String zone) {
        this.repository = repository;
        this.events = events;
        this.jsonMapper = jsonMapper;
        this.zone = ZoneId.of(zone);
    }

    /**
     * Nowa propozycja (DRAFT) po walidacji. Plan bez wydarzeń też jest propozycją (np. same posiłki),
     * ale nieprawidłowy (nakładanie, budżet) – nie: wtedy 400 z listą problemów.
     *
     * @param requestParams parametry plannera (nextParams) – zapisane do późniejszych zmian poleceniem
     */
    @Transactional
    public DayPlanDto saveDraft(UUID userId, LocalDate date, LocalTime start, LocalTime end, List<ScheduleItem> items,
                                String summary, Object requestParams) {
        String params = requestParams == null ? null : jsonMapper.writeValueAsString(requestParams);
        validateOrThrow(items, date, start, end, budget(params));
        repository.deleteAll(repository.findByUserIdAndPlanDateAndStatus(userId, date, DayPlan.Status.DRAFT));
        repository.flush();
        DayPlan plan = new DayPlan(userId, date, start, end);
        plan.setSummary(summary);
        plan.setRequestParams(params);
        plan.replaceItems(items.stream().map(DayPlanItem::new).toList());
        return toDto(repository.save(plan));
    }

    /** Akceptacja szkicu: jedyna droga do ACCEPTED poza edycją z frontendu. Ponowna akceptacja nic nie psuje. */
    @Transactional
    public DayPlanDto accept(UUID userId, UUID planId) {
        DayPlan plan = owned(userId, planId);
        if (plan.getStatus() == DayPlan.Status.ACCEPTED) {
            return toDto(plan);
        }
        replaceAcceptedFor(userId, plan);
        plan.setStatus(DayPlan.Status.ACCEPTED);
        return toDto(repository.saveAndFlush(plan));
    }

    @Transactional(readOnly = true)
    public DayPlanDto get(UUID userId, UUID planId) {
        return toDto(owned(userId, planId));
    }

    /** Plan na dzień: zaakceptowany, a gdy go nie ma – najnowsza propozycja (DRAFT). Brak = 404. */
    @Transactional(readOnly = true)
    public DayPlanDto forDate(UUID userId, LocalDate date) {
        return findForDate(userId, date).orElseThrow(() -> ApiException.of(HttpStatus.NOT_FOUND, "DAY_PLAN_NOT_FOUND",
                "Brak planu na " + date + "."));
    }

    @Transactional(readOnly = true)
    public Optional<DayPlanDto> findForDate(UUID userId, LocalDate date) {
        return repository.findByUserIdAndPlanDateOrderByUpdatedAtDesc(userId, date).stream()
                .min(Comparator.comparing((DayPlan p) -> p.getStatus() == DayPlan.Status.ACCEPTED ? 0 : 1))
                .map(this::toDto);
    }

    /** Parametry plannera zapisanego planu (do zmiany planu poleceniem). */
    @Transactional(readOnly = true)
    public Optional<String> requestParams(UUID userId, UUID planId) {
        return Optional.ofNullable(owned(userId, planId).getRequestParams());
    }

    /**
     * Edycja z frontendu: nowa lista punktów w nowej kolejności. Koszt przeliczamy, a konflikty godzin,
     * godziny wydarzeń i budżet sprawdzamy jak przy generowaniu (400 z listą problemów).
     */
    @Transactional
    public DayPlanDto update(UUID userId, UUID planId, UpdateRequest request) {
        DayPlan plan = owned(userId, planId);
        List<ScheduleItem> items = request.items().stream().map(DayPlanService::toScheduleItem).toList();
        requireValidRoutes(items);
        LocalTime start = request.startTime() != null ? request.startTime() : earliest(items, plan.getStartTime());
        LocalTime end = request.endTime() != null ? request.endTime() : latest(items, plan.getEndTime());
        if (!start.isBefore(end)) {
            throw ApiException.badRequest("DAY_PLAN_INVALID", "Początek planu musi być przed końcem.");
        }
        validateOrThrow(items, plan.getPlanDate(), start, end, budget(plan.getRequestParams()));
        plan.setStartTime(start);
        plan.setEndTime(end);
        plan.replaceItems(items.stream().map(DayPlanItem::new).toList());
        if (request.status() == DayPlan.Status.ACCEPTED && plan.getStatus() == DayPlan.Status.DRAFT) {
            replaceAcceptedFor(userId, plan);
            plan.setStatus(DayPlan.Status.ACCEPTED);
        }
        return toDto(repository.saveAndFlush(plan));
    }

    @Transactional
    public void delete(UUID userId, UUID planId) {
        repository.delete(owned(userId, planId));
    }

    // ---------------------------------------------------------------- pomocnicze

    private DayPlan owned(UUID userId, UUID planId) {
        return repository.findByIdAndUserId(planId, userId)
                .orElseThrow(() -> ApiException.of(HttpStatus.NOT_FOUND, "DAY_PLAN_NOT_FOUND", "Nie ma takiego planu."));
    }

    private void replaceAcceptedFor(UUID userId, DayPlan plan) {
        List<DayPlan> previous = repository.findByUserIdAndPlanDateAndStatus(userId, plan.getPlanDate(), DayPlan.Status.ACCEPTED)
                .stream().filter(p -> !p.getId().equals(plan.getId())).toList();
        repository.deleteAll(previous);
        repository.flush(); // najpierw usunięcie – indeks pozwala na jeden zaakceptowany plan dziennie
    }

    private void validateOrThrow(List<ScheduleItem> items, LocalDate date, LocalTime start, LocalTime end, BigDecimal budget) {
        List<String> problems = DayPlanValidator.validate(items, date, start, end, budget, this::findEvent, zone);
        if (!problems.isEmpty()) {
            throw ApiException.of(HttpStatus.BAD_REQUEST, "DAY_PLAN_INVALID",
                    "Plan ma błędy: " + String.join(" ", problems), Map.of("errors", problems));
        }
    }

    /** Trasa TRANSIT trafia do kolumny jsonb – zły JSON to błąd klienta (400), nie bazy (500). */
    private void requireValidRoutes(List<ScheduleItem> items) {
        for (ScheduleItem item : items) {
            if (item.route() == null) {
                continue;
            }
            try {
                if (!jsonMapper.readTree(item.route()).isObject()) {
                    throw new IllegalArgumentException();
                }
            } catch (RuntimeException e) {
                throw ApiException.badRequest("DAY_PLAN_INVALID", "„" + item.title() + "”: trasa ma zły format.");
            }
        }
    }

    private Optional<EventDto> findEvent(String id) {
        try {
            return Optional.of(events.getById(id));
        } catch (EventNotFoundException e) {
            return Optional.empty();
        }
    }

    /** Budżet z zapisanych parametrów plannera (pole budget w nextParams); null = bez limitu. */
    private BigDecimal budget(String requestParams) {
        if (requestParams == null) {
            return null;
        }
        JsonNode budget = jsonMapper.readTree(requestParams).path("budget");
        return budget.isNumber() ? budget.decimalValue() : null;
    }

    private static ScheduleItem toScheduleItem(ItemInput in) {
        return new ScheduleItem(in.type(), blankToNull(in.eventId()), in.title().strip(), blankToNull(in.description()),
                in.startTime(), in.endTime(), blankToNull(in.location()), blankToNull(in.address()), in.estimatedCost(),
                in.travelTimeMinutes(), blankToNull(in.url()),
                in.type() == DayPlanItem.Type.TRANSIT ? blankToNull(in.route()) : null);
    }

    private static LocalTime earliest(List<ScheduleItem> items, LocalTime fallback) {
        return items.stream().map(ScheduleItem::startTime).min(Comparator.naturalOrder())
                .map(t -> t.isBefore(fallback) ? t : fallback).orElse(fallback);
    }

    private static LocalTime latest(List<ScheduleItem> items, LocalTime fallback) {
        return items.stream().map(ScheduleItem::endTime).max(Comparator.naturalOrder())
                .map(t -> t.isAfter(fallback) ? t : fallback).orElse(fallback);
    }

    private DayPlanDto toDto(DayPlan plan) {
        List<ItemDto> items = plan.getItems().stream()
                .sorted(Comparator.comparingInt(DayPlanItem::getOrderIndex))
                .map(i -> new ItemDto(i.getId(), i.getOrderIndex(), i.getType(), i.getTitle(), i.getDescription(),
                        i.getStartTime(), i.getEndTime(), i.getLocation(), i.getAddress(), i.getEstimatedCost(),
                        i.getTravelTimeMinutes(), i.getEventId(), i.getUrl(), i.getRoute()))
                .toList();
        return new DayPlanDto(plan.getId(), plan.getPlanDate(), plan.getStatus(), plan.getStartTime(), plan.getEndTime(),
                items.size(), plan.getTotalEstimatedCost(), plan.isCostIncomplete(), budget(plan.getRequestParams()),
                plan.getSummary(), items, plan.getCreatedAt(), plan.getUpdatedAt());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
