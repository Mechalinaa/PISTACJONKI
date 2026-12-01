package pl.smartapp.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.common.error.ApiException;

import java.util.Set;

/**
 * Prawdziwa weryfikacja ID tokenu Google - bez SDK Google'a, sam NimbusJwtDecoder.
 * Klucze publiczne Google'a (JWKS) Nimbus pobiera przy pierwszym użyciu i cache'uje.
 */
@Component
class NimbusGoogleIdTokenDecoder implements GoogleIdTokenDecoder {

    static final String JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    /** Google podaje wystawcę w dwóch wariantach - oba są poprawne (dokumentacja GIS). */
    static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final String clientId;
    private final NimbusJwtDecoder decoder;

    NimbusGoogleIdTokenDecoder(@Value("${app.google.client-id:}") String clientId) {
        this.clientId = clientId;
        this.decoder = NimbusJwtDecoder.withJwkSetUri(JWKS_URI)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                claim(jwt -> jwt.getIssuer() != null && ISSUERS.contains(jwt.getIssuer().toString()), "Nieprawidłowy wystawca"),
                claim(jwt -> jwt.getAudience() != null && jwt.getAudience().contains(clientId), "Nieprawidłowy odbiorca")));
    }

    @Override
    public Jwt decode(String idToken) throws JwtException {
        if (clientId == null || clientId.isBlank()) {
            throw ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_LOGIN_DISABLED",
                    "Logowanie przez Google nie jest skonfigurowane (brak GOOGLE_CLIENT_ID).");
        }
        return decoder.decode(idToken);
    }

    private static OAuth2TokenValidator<Jwt> claim(java.util.function.Predicate<Jwt> test, String description) {
        return jwt -> test.test(jwt)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
