package pl.smartapp.backend.auth;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Weryfikuje ID token z Google Identity Services: podpis (JWKS), iss, aud == GOOGLE_CLIENT_ID, exp.
 * Osobny interfejs (a nie kolejny bean JwtDecoder), żeby:
 *  - nie mylić go z dekoderem JWT backendu używanym przez resource server,
 *  - w testach podmienić go na fałszywy bez łączenia się z Google.
 * Sprawdzenie email_verified jest w {@link AuthService}, więc testy z fałszywym dekoderem też je pokrywają.
 */
public interface GoogleIdTokenDecoder {

    /** @throws JwtException gdy token jest nieprawidłowy (podpis, wystawca, odbiorca, ważność). */
    Jwt decode(String idToken) throws JwtException;
}
