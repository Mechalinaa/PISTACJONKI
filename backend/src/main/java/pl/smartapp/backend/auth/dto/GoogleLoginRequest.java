package pl.smartapp.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** idToken = pole "credential" z odpowiedzi Google Identity Services. */
public record GoogleLoginRequest(
        @NotBlank String idToken
) {
}
