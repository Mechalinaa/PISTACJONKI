package pl.smartapp.backend.auth.dto;

import pl.smartapp.backend.profiles.dto.MeDto;

import java.time.Instant;

/**
 * Odpowiedź każdego sposobu logowania. Klient wysyła token w nagłówku "Authorization: Bearer {token}".
 * Po expiresAt (24 h) trzeba zalogować się ponownie (brak refresh tokenów).
 */
public record AuthResponse(
        String token,
        String tokenType,
        Instant expiresAt,
        MeDto me
) {
}
