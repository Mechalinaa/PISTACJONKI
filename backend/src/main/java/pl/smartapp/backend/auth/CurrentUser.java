package pl.smartapp.backend.auth;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * Id zalogowanego użytkownika z JWT backendu (claim "sub").
 * Kontrolery biorą {@code @AuthenticationPrincipal Jwt} i od razu zamieniają go na UUID -
 * serwisy nie znają Spring Security.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
