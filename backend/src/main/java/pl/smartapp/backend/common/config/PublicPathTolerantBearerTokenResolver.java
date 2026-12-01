package pl.smartapp.backend.common.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Wyciąga token z nagłówka Authorization: Bearer, ale na ścieżkach PUBLICZNYCH ignoruje token zły lub wygasły.
 *
 * Problem: resource server sprawdza token, zanim spojrzy na reguły dostępu. Stary token zapamiętany
 * w przeglądarce dawał więc 401 nawet na GET /api/events - przeglądanie bez logowania przestawało działać.
 *
 * Rozwiązanie: na ścieżkach publicznych (wszystko poza listą "wymaga logowania") sprawdzamy token
 * tym samym dekoderem co resource server. Poprawny -> przekazujemy dalej (np. signed-url zaloguje id
 * użytkownika). Zły / wygasły / zniekształcony -> udajemy, że go nie ma, i żądanie idzie jako anonimowe.
 * Na ścieżkach wymagających logowania nic się nie zmienia: zły token = 401, frontend pokazuje logowanie.
 *
 * Koszt: poprawny token na publicznej ścieżce jest dekodowany dwa razy (HS256, mikrosekundy).
 * Alternatywa - osobny SecurityFilterChain bez resource servera dla ścieżek publicznych - nie pozwoliłaby
 * rozpoznać zalogowanego użytkownika na signed-url.
 */
final class PublicPathTolerantBearerTokenResolver implements BearerTokenResolver {

    private final DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
    private final RequestMatcher authenticatedPaths;
    private final JwtDecoder jwtDecoder;

    PublicPathTolerantBearerTokenResolver(RequestMatcher authenticatedPaths, JwtDecoder jwtDecoder) {
        this.authenticatedPaths = authenticatedPaths;
        this.jwtDecoder = jwtDecoder;
    }

    @Override
    public String resolve(HttpServletRequest request) {
        if (authenticatedPaths.matches(request)) {
            return delegate.resolve(request); // ścisło: zły token -> 401
        }
        try {
            String token = delegate.resolve(request);
            if (token == null) {
                return null;
            }
            jwtDecoder.decode(token);
            return token;
        } catch (JwtException | OAuth2AuthenticationException e) {
            // Zły, wygasły albo zniekształcony nagłówek na publicznej ścieżce - traktujemy jak brak tokenu.
            // Nie logujemy tokenu.
            return null;
        }
    }
}
