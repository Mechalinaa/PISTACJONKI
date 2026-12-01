package pl.smartapp.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** Celowo bez walidacji formatu/długości - każdy błąd logowania ma wyglądać tak samo (401). */
public record LoginRequest(
        @NotBlank String email,
        @NotBlank String password
) {

    /** Spacje z autouzupełniania / kopiowania nie mogą psuć walidacji ani logowania. */
    public LoginRequest {
        email = email == null ? null : email.trim();
    }
}
