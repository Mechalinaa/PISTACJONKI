package pl.smartapp.backend.auth;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Wydaje JWT backendu. Ważność 24 h, bez refresh tokenów i bez sesji - wylogowanie = klient usuwa token.
 * W tokenie jest tylko id konta (sub): żadnych emaili ani danych profilu (token bywa logowany przez proxy).
 */
@Service
class TokenService {

    static final Duration VALIDITY = Duration.ofHours(24);

    private final JwtEncoder encoder;
    private final Clock clock;

    TokenService(JwtEncoder encoder, Clock clock) {
        this.encoder = encoder;
        this.clock = clock;
    }

    IssuedToken issue(UUID userId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(VALIDITY);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, expiresAt);
    }

    record IssuedToken(String value, Instant expiresAt) {
    }
}
