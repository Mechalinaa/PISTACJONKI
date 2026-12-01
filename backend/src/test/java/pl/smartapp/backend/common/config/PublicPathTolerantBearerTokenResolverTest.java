package pl.smartapp.backend.common.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Jednostkowo, bez kontekstu Springa - wersja z całym łańcuchem filtrów jest w PublicAccessIntegrationTest. */
class PublicPathTolerantBearerTokenResolverTest {

    private static final SecretKey KEY =
            new SecretKeySpec("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8), "HmacSHA256");

    private final PublicPathTolerantBearerTokenResolver resolver = new PublicPathTolerantBearerTokenResolver(
            PathPatternRequestMatcher.withDefaults().matcher("/api/me/**"),
            NimbusJwtDecoder.withSecretKey(KEY).macAlgorithm(MacAlgorithm.HS256).build());

    @Test
    void publicPathIgnoresExpiredAndGarbageTokens() {
        assertThat(resolver.resolve(request("/api/events", token(Instant.now().minus(1, ChronoUnit.HOURS))))).isNull();
        assertThat(resolver.resolve(request("/api/events", "nie-jest-jwt"))).isNull();
        assertThat(resolver.resolve(request("/api/events", "zły token ze spacją"))).isNull(); // zniekształcony nagłówek
        assertThat(resolver.resolve(request("/api/events", null))).isNull();
    }

    @Test
    void publicPathKeepsValidToken() {
        String valid = token(Instant.now().plus(1, ChronoUnit.HOURS));
        assertThat(resolver.resolve(request("/api/elevenlabs/signed-url", valid))).isEqualTo(valid);
    }

    @Test
    void protectedPathPassesEvenBadTokenSoThatItEndsWith401() {
        assertThat(resolver.resolve(request("/api/me/profile", "nie-jest-jwt"))).isEqualTo("nie-jest-jwt");
    }

    private static MockHttpServletRequest request(String path, String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }
        return request;
    }

    private static String token(Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("00000000-0000-0000-0000-000000000001")
                .issuedAt(expiresAt.minus(2, ChronoUnit.HOURS))
                .expiresAt(expiresAt)
                .build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(KEY))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
