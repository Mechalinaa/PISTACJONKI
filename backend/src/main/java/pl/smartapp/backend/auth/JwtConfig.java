package pl.smartapp.backend.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * JWT backendu: HS256, sekret JWT_SECRET z .env.
 *
 * Brak JWT_SECRET (dev, testy, CI) -> losowy klucz na czas życia procesu + ostrzeżenie w logu.
 * Dzięki temu w repozytorium nie ma żadnego "domyślnego" sekretu, a lokalnie wszystko działa
 * (tokeny tracą ważność po restarcie - to akceptowalne poza demo).
 */
@Slf4j
@Configuration
class JwtConfig {

    static final String ISSUER = "smartapp-backend";
    private static final int MIN_SECRET_BYTES = 32; // HS256 wymaga klucza >= 256 bitów

    @Bean
    SecretKey jwtSecretKey(@Value("${app.jwt.secret:}") String secret) {
        byte[] bytes;
        if (secret == null || secret.isBlank()) {
            log.warn("Brak JWT_SECRET - używam losowego klucza; tokeny stracą ważność po restarcie. Ustaw JWT_SECRET w .env.");
            bytes = new byte[MIN_SECRET_BYTES];
            new SecureRandom().nextBytes(bytes);
        } else {
            bytes = secret.getBytes(StandardCharsets.UTF_8);
            if (bytes.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException("JWT_SECRET musi mieć co najmniej " + MIN_SECRET_BYTES + " bajtów");
            }
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSecretKey));
    }

    /**
     * Używany przez resource server do weryfikacji tokenu z nagłówka Authorization: Bearer.
     * Sprawdza podpis, wystawcę, ważność (exp) i to, czy konto nie zostało zablokowane po wydaniu tokenu.
     */
    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecretKey, AppUserRepository users) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(), new JwtIssuerValidator(ISSUER), activeAccount(users)));
        return decoder;
    }

    /**
     * Token zablokowanego konta (app_user.active = false) przestaje działać od razu, a nie dopiero po 24 h:
     * na endpointach wymagających logowania -> 401, na publicznych -> żądanie anonimowe
     * (PublicPathTolerantBearerTokenResolver). Usunięte konto obsługuje AppUserRepository#requireById
     * (401 ACCOUNT_NOT_FOUND), więc tu odrzucamy tylko konta istniejące i nieaktywne.
     * Koszt: jedno zapytanie po kluczu głównym na żądanie z tokenem.
     */
    static OAuth2TokenValidator<Jwt> activeAccount(AppUserRepository users) {
        OAuth2Error disabled = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "Konto jest nieaktywne", null);
        return jwt -> {
            UUID userId;
            try {
                userId = UUID.fromString(jwt.getSubject());
            } catch (IllegalArgumentException | NullPointerException e) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "Nieprawidłowy identyfikator konta", null));
            }
            return users.existsByIdAndActiveFalse(userId)
                    ? OAuth2TokenValidatorResult.failure(disabled)
                    : OAuth2TokenValidatorResult.success();
        };
    }
}
