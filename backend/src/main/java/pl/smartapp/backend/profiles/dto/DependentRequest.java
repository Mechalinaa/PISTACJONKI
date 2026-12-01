package pl.smartapp.backend.profiles.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import pl.smartapp.backend.profiles.Relation;

import java.math.BigDecimal;
import java.util.List;

/**
 * POST / PUT podopiecznego - pełna zamiana jak w SelfProfileRequest.
 * birthYear jest opcjonalny, ale zalecany (wydarzenia mają audience.ageMin).
 */
public record DependentRequest(
        @NotBlank @Size(max = 100) String displayName,
        @NotNull Relation relation,
        @Min(1900) @Max(2100) Integer birthYear,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal maxBudget,
        @Size(max = 10) List<@Pattern(regexp = "[a-zA-Z]{2}", message = "musi być kodem ISO 639-1, np. pl") String> languages,
        @Size(max = 80) List<String> labels,
        @Size(max = 500) String note
) {
}
