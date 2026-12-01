package pl.smartapp.backend.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Osobny łańcuch bezpieczeństwa dla /api/admin/** (import wydarzeń ze scraperów).
 *
 * Dlaczego osobny: admin nie używa JWT użytkowników, tylko jednego sekretu z konfiguracji (IMPORT_TOKEN)
 * w nagłówku X-Import-Token. @Order przed głównym łańcuchem + securityMatcher sprawiają, że żądania
 * /api/admin/** obsługuje wyłącznie ten łańcuch, a SecurityConfig ich w ogóle nie widzi.
 *
 * Kolejność sprawdzeń (filtr AdminTokenFilter):
 *  1. pusty IMPORT_TOKEN  -> 503 (import wyłączony - bezpieczny stan domyślny);
 *  2. brak / zły token     -> 401 (porównanie w czasie stałym, token nigdy nie trafia do logów);
 *  3. Content-Length > limit -> 413 (od razu, bez czytania body; bez Content-Length limit pilnuje ImportRequestReader).
 * Uprawnienie dostaje tylko POST /api/admin/events/import; inne ścieżki admina -> 403.
 */
@Configuration
class AdminSecurityConfig {

    static final String TOKEN_HEADER = "X-Import-Token";

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain adminSecurityFilterChain(HttpSecurity http,
                                                 @Value("${app.import.token:}") String importToken,
                                                 @Value("${app.import.max-body-size}") DataSize maxBodySize)
            throws Exception {
        AdminTokenFilter tokenFilter = new AdminTokenFilter(importToken, maxBodySize.toBytes());
        return http
                .securityMatcher("/api/admin/**")
                .csrf(AbstractHttpConfigurer::disable) // bezstanowo, bez ciasteczek
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .addFilterBefore(tokenFilter, AuthorizationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, e) -> AdminTokenFilter.writeProblem(response,
                                HttpStatus.UNAUTHORIZED, "INVALID_IMPORT_TOKEN", AdminTokenFilter.UNAUTHORIZED_DETAIL))
                        .accessDeniedHandler((request, response, e) -> AdminTokenFilter.writeProblem(response,
                                HttpStatus.FORBIDDEN, "FORBIDDEN", "Brak dostępu.")))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/admin/events/import").hasRole(AdminTokenFilter.ROLE)
                        .anyRequest().denyAll())
                .build();
    }

    /**
     * Sprawdza X-Import-Token. Tworzony przez new (nie jako @Bean), żeby Spring Boot nie zarejestrował go
     * dodatkowo jako globalnego filtra servletów dla wszystkich ścieżek.
     */
    @Slf4j
    static final class AdminTokenFilter extends OncePerRequestFilter {

        static final String ROLE = "IMPORTER";
        static final String UNAUTHORIZED_DETAIL = "Brak lub nieprawidłowy nagłówek " + TOKEN_HEADER + ".";

        /** null = import wyłączony. Trzymamy skrót SHA-256, żeby porównywać tablice tej samej długości. */
        private final byte[] expectedHash;
        private final long maxBodyBytes;

        AdminTokenFilter(String token, long maxBodyBytes) {
            String trimmed = token == null ? "" : token.strip();
            this.expectedHash = trimmed.isEmpty() ? null : sha256(trimmed);
            this.maxBodyBytes = maxBodyBytes;
            if (expectedHash == null) {
                log.info("Import wydarzeń wyłączony: brak IMPORT_TOKEN (POST /api/admin/** odpowie 503)");
            }
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (expectedHash == null) {
                writeProblem(response, HttpStatus.SERVICE_UNAVAILABLE, "IMPORT_DISABLED",
                        "Import jest wyłączony: ustaw zmienną IMPORT_TOKEN w konfiguracji backendu.");
                return;
            }
            String provided = request.getHeader(TOKEN_HEADER);
            // MessageDigest.isEqual porównuje w czasie stałym - czas odpowiedzi nie zdradza, ile znaków pasuje.
            if (provided == null || !MessageDigest.isEqual(expectedHash, sha256(provided.strip()))) {
                log.warn("Odrzucono żądanie {} {}: brak lub zły {}", request.getMethod(), request.getRequestURI(),
                        TOKEN_HEADER);
                writeProblem(response, HttpStatus.UNAUTHORIZED, "INVALID_IMPORT_TOKEN", UNAUTHORIZED_DETAIL);
                return;
            }
            if (request.getContentLengthLong() > maxBodyBytes) {
                writeProblem(response, HttpStatus.CONTENT_TOO_LARGE, "IMPORT_TOO_LARGE",
                        "Body importu przekracza limit " + DataSize.ofBytes(maxBodyBytes).toMegabytes()
                                + " MB. Podziel paczkę na mniejsze zakresy dat.");
                return;
            }

            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "importer", null, AuthorityUtils.createAuthorityList("ROLE_" + ROLE)));
            SecurityContextHolder.setContext(context);
            try {
                chain.doFilter(request, response);
            } finally {
                SecurityContextHolder.clearContext();
            }
        }

        /** Treść jest stała (bez danych z żądania), więc składamy JSON ręcznie - bez ryzyka wstrzyknięcia. */
        static void writeProblem(HttpServletResponse response, HttpStatus status, String code, String detail)
                throws IOException {
            response.setStatus(status.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                    + "\",\"status\":" + status.value() + ",\"detail\":\"" + detail + "\",\"code\":\"" + code + "\"}");
        }

        private static byte[] sha256(String value) {
            try {
                return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("Brak SHA-256 w JVM", e);
            }
        }
    }
}
