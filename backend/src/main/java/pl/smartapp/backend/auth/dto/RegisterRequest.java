package pl.smartapp.backend.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Hasło: min. 8 znaków; max 72, bo BCrypt i tak bierze pod uwagę tylko 72 bajty. */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 8, max = 72, message = "musi mieć od 8 do 72 znaków") String password,
        @NotBlank @Size(max = 100) String displayName
) {

    /** Spacje z autouzupełniania / kopiowania nie mogą psuć walidacji ani logowania. */
    public RegisterRequest {
        email = email == null ? null : email.trim();
    }
}
