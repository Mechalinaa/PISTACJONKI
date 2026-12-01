package pl.smartapp.backend.groups.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /api/groups i PATCH /api/groups/{id}. */
public record GroupNameRequest(
        @NotBlank @Size(max = 100) String name
) {
}
