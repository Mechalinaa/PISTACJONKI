package pl.smartapp.backend.planner;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * POST /api/plans/adjust: poprzednie żądanie (pole "request" z odpowiedzi planu) + krótkie polecenie po polsku,
 * np. "bliżej", "bez wieczoru", "za darmo". Lista poleceń: {@link AdjustCommandParser}.
 */
public record AdjustRequest(
        @NotNull @Valid PlanRequest request,
        @NotBlank String command
) {
}
