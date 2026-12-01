package pl.smartapp.backend.support;

import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import pl.smartapp.backend.auth.GoogleIdTokenDecoder;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fałszywy dekoder ID tokenów Google - testy nie łączą się z Google.
 * Test rejestruje "token" z wybranymi claimami; nieznany token = nieprawidłowy podpis.
 * Sprawdzanie email_verified i łączenie kont dzieje się dalej w prawdziwym AuthService.
 */
public class FakeGoogleIdTokenDecoder implements GoogleIdTokenDecoder {

    private final Map<String, Jwt> tokens = new ConcurrentHashMap<>();

    /** Zwraca wartość "ID tokenu" do wysłania w POST /api/auth/google. */
    public String issue(String sub, String email, boolean emailVerified, String name) {
        String value = "fake-google-" + UUID.randomUUID();
        Instant now = Instant.now();
        tokens.put(value, Jwt.withTokenValue(value)
                .header("alg", "RS256")
                .issuer("https://accounts.google.com")
                .subject(sub)
                .audience(java.util.List.of("test-client-id"))
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("name", name)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build());
        return value;
    }

    @Override
    public Jwt decode(String idToken) throws JwtException {
        Jwt jwt = tokens.get(idToken);
        if (jwt == null) {
            throw new BadJwtException("Nieprawidłowy token (fałszywy dekoder)");
        }
        return jwt;
    }
}
