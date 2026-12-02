package pl.smartapp.backend.dayplans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Kontrakt REST planów dnia (/api/day-plans). Godziny w formacie HH:mm (czas lokalny Europe/Warsaw). */
public final class DayPlanDtos {

    private DayPlanDtos() {
    }

    /**
     * @param activityCount      liczba punktów planu (bez względu na typ)
     * @param totalEstimatedCost suma znanych kosztów; null = żaden koszt nie jest znany
     * @param costIncomplete     true = część wydarzeń ma nieznaną cenę (suma to dolne oszacowanie)
     * @param budget             limit z rozmowy / profilu (null = bez limitu)
     */
    public record DayPlanDto(
            UUID id,
            LocalDate date,
            DayPlan.Status status,
            LocalTime startTime,
            LocalTime endTime,
            int activityCount,
            BigDecimal totalEstimatedCost,
            boolean costIncomplete,
            BigDecimal budget,
            String summary,
            List<ItemDto> items,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record ItemDto(
            UUID id,
            int orderIndex,
            DayPlanItem.Type type,
            String title,
            String description,
            LocalTime startTime,
            LocalTime endTime,
            String location,
            String address,
            BigDecimal estimatedCost,
            Integer travelTimeMinutes,
            String eventId,
            String url,
            String route
    ) {
    }

    /**
     * PUT /api/day-plans/{id}: pełna nowa lista punktów (kolejność = kolejność w tablicy) i opcjonalnie status.
     * status = ACCEPTED akceptuje szkic; zaakceptowany plan po edycji zostaje zaakceptowany.
     */
    public record UpdateRequest(
            DayPlan.Status status,
            LocalTime startTime,
            LocalTime endTime,
            @NotNull @Size(max = 40) List<@Valid ItemInput> items
    ) {
    }

    /** Punkt z edycji. EVENT musi wskazywać istniejące wydarzenie (eventId); jego godziny sprawdza walidacja. */
    public record ItemInput(
            @NotNull DayPlanItem.Type type,
            String eventId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 1000) String description,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @Size(max = 300) String location,
            @Size(max = 300) String address,
            @PositiveOrZero BigDecimal estimatedCost,
            @PositiveOrZero Integer travelTimeMinutes,
            @Size(max = 1000) String url,
            @Size(max = 60000) String route
    ) {
    }
}
