package pl.smartapp.backend.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import pl.smartapp.backend.auth.AgentSessionTokens;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Uwierzytelnia webhooki agenta głosowego tokenem rozmowy (nagłówek X-Agent-Session, patrz AgentSessionTokens).
 *
 *  - działa TYLKO na ścieżkach z AGENT_SESSION_PATHS w SecurityConfig („Mój dzień”, plany dnia, preferencje dla agenta);
 *    na innych ścieżkach nagłówek jest ignorowany, więc token rozmowy nie otwiera konta, profili ani grup;
 *  - nagłówek Authorization (JWT z aplikacji) ma pierwszeństwo – wtedy filtr nic nie robi;
 *  - zły lub wygasły token = 401 AGENT_SESSION_REQUIRED (agent czyta zdanie i nie ogłasza sukcesu).
 *
 * Po sukcesie kontrolery dostają zwykły {@code @AuthenticationPrincipal Jwt} z subject = id użytkownika,
 * więc te same endpointy i serwisy obsługują aplikację i agenta (jeden mechanizm zapisu).
 * Celowo nie jest beanem Springa – inaczej Boot zarejestrowałby go drugi raz jako filtr serwletów.
 */
final class AgentSessionAuthenticationFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Agent-Session";
    static final String AUTHORITY = "AGENT_SESSION";

    private static final Logger log = LoggerFactory.getLogger(AgentSessionAuthenticationFilter.class);

    private final AgentSessionTokens tokens;
    private final RequestMatcher agentPaths;
    private final ProblemDetailSecurityHandler rejected = ProblemDetailSecurityHandler.agentSessionRequired();

    AgentSessionAuthenticationFilter(AgentSessionTokens tokens, RequestMatcher agentPaths) {
        this.tokens = tokens;
        this.agentPaths = agentPaths;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = request.getHeader(HEADER);
        if (agentPaths.matches(request) && request.getHeader(HttpHeaders.AUTHORIZATION) == null) {
            log.info("agent-session {} {}: header {}", request.getMethod(), request.getRequestURI(), describe(token));
        }
        if (token == null || request.getHeader(HttpHeaders.AUTHORIZATION) != null || !agentPaths.matches(request)) {
            chain.doFilter(request, response);
            return;
        }
        Optional<UUID> userId = tokens.resolve(token);
        if (userId.isEmpty()) {
            rejected.commence(request, response, null);
            return;
        }
        Instant now = Instant.now();
        Jwt principal = Jwt.withTokenValue("agent-session")
                .header("alg", "none")
                .subject(userId.get().toString())
                .claim("via", "agent-session")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new JwtAuthenticationToken(principal, List.of(new SimpleGrantedAuthority(AUTHORITY))));
        SecurityContextHolder.setContext(context);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // Do diagnostyki: rodzaj wartości nagłówka, nigdy sam token
    static String describe(String token) {
        if (token == null) return "brak";
        if (token.isBlank()) return "pusty";
        if (token.contains("{{")) return "niepodstawiona zmienna (" + token.length() + " zn.)";
        return "obecny (" + token.length() + " zn.)";
    }
}
