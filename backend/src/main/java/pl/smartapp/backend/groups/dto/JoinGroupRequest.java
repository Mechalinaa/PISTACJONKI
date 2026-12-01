package pl.smartapp.backend.groups.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Kod z linku /join/{kod} albo wpisany ręcznie. Wielkość liter, spacje i myślniki nie mają znaczenia. */
public record JoinGroupRequest(
        @NotBlank @Size(max = 20) String code
) {
}
