package pl.smartapp.backend.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import pl.smartapp.backend.auth.AgentSessionTokens;

import java.util.Arrays;
import java.util.List;

/**
 * Bezpieczeństwo:
 *  - bezstanowo (bez sesji i ciasteczek), więc CSRF nie jest potrzebne;
 *  - logowanie = JWT backendu w nagłówku Authorization: Bearer (resource server, dekoder HS256 w auth/JwtConfig);
 *  - aplikacja działa bez logowania. Publiczne są: wydarzenia, słownik etykiet, dzielnice, narzędzia agenta
 *    głosowego (/api/agent/**, tylko odczyt), signed URL ElevenLabs (chroniony limiterem, nie logowaniem),
 *    plan dnia (POST /api/plans, /api/plans/adjust, /api/agent/plans - bezstanowy) i endpointy logowania;
 *  - logowania wymagają: konto (/api/me), profile, podopieczni, grupy, profil połączony,
 *    „Wybieram się” / „Mój dzień” i plany dnia (/api/day-plans, /api/agent/day-plans, /api/agent/me);
 *  - na ścieżkach AGENT_SESSION_PATHS zamiast JWT działa też token rozmowy z agentem (AgentSessionAuthenticationFilter);
 *  - /api/admin/** zablokowane - w etapie 2 dostanie autoryzację tokenem z .env;
 *  - wszystko, czego nie wymieniliśmy, jest zablokowane (bezpieczny domyślny stan).
 *
 * Token na endpointach publicznych (PublicPathTolerantBearerTokenResolver):
 *  - poprawny token jest uwzględniany (np. signed-url loguje id użytkownika);
 *  - nieprawidłowy lub wygasły token jest IGNOROWANY - żądanie idzie jako anonimowe, bez 401.
 *    Stary token w przeglądarce nie psuje więc przeglądania bez logowania.
 * Na endpointach wymagających logowania brak / zły / wygasły token = 401 (frontend pokazuje logowanie).
 */
@Configuration
public class SecurityConfig {

    /**
     * Ścieżki, na których działa też token rozmowy z agentem (nagłówek X-Agent-Session):
     * „Wybieram się” / „Mój dzień”, plany dnia i narzędzia agenta dla zalogowanego użytkownika.
     */
    static final String[] AGENT_SESSION_PATHS = {
            "/api/events/*/participation", "/api/events/my-day",
            "/api/day-plans", "/api/day-plans/**",
            "/api/agent/day-plans", "/api/agent/day-plans/**", "/api/agent/me/**"};

    private static final String[] AUTHENTICATED = {
            "/api/me", "/api/me/**", "/api/groups", "/api/groups/**", "/api/profiles/**",
            "/api/events/*/participation", "/api/events/my-day",
            "/api/day-plans", "/api/day-plans/**",
            "/api/agent/day-plans", "/api/agent/day-plans/**", "/api/agent/me/**"};

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder, AgentSessionTokens agentSessions)
            throws Exception {
        ProblemDetailSecurityHandler unauthorized = ProblemDetailSecurityHandler.unauthorized();
        ProblemDetailSecurityHandler forbidden = ProblemDetailSecurityHandler.forbidden();
        ProblemDetailSecurityHandler agentSessionRequired = ProblemDetailSecurityHandler.agentSessionRequired();
        // Brak tokenu: na endpointach wymagających logowania -> 401 (frontend pokaże logowanie),
        // na zablokowanych (admin, nieznane ścieżki) -> 403 jak dotąd.
        // Narzędzie agenta bez tokenu rozmowy (gość) -> 401 ze zdaniem dla modelu, że nic nie zapisano.
        RequestMatcher authenticatedPaths = matchers(AUTHENTICATED);
        RequestMatcher agentPaths = matchers(AGENT_SESSION_PATHS);
        RequestMatcher agentOnlyPaths = matchers("/api/agent/**");
        AuthenticationEntryPoint entryPoint = (request, response, ex) -> {
            boolean agentCall = agentOnlyPaths.matches(request)
                    || request.getHeader(AgentSessionAuthenticationFilter.HEADER) != null;
            if (authenticatedPaths.matches(request)) {
                (agentCall ? agentSessionRequired : unauthorized).commence(request, response, ex);
            } else {
                forbidden.commence(request, response, ex);
            }
        };
        return http
                .addFilterBefore(new AgentSessionAuthenticationFilter(agentSessions, agentPaths),
                        BearerTokenAuthenticationFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults()) // użyje beana CorsConfigurationSource poniżej
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(new PublicPathTolerantBearerTokenResolver(authenticatedPaths, jwtDecoder))
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(unauthorized))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(forbidden))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/admin/**").denyAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll() // preflight CORS
                        // Przed regułami publicznymi: „Mój dzień” leży pod /api/events/**, plany agenta pod /api/agent/**.
                        .requestMatchers(AUTHENTICATED).authenticated()
                        .requestMatchers("/api/events", "/api/events/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/labels").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/districts").permitAll()
                        // Narzędzia agenta głosowego: wołane serwer-serwer przez ElevenLabs, tylko odczyt.
                        .requestMatchers(HttpMethod.GET, "/api/agent/**").permitAll()
                        // Plan dnia (bezstanowy, nic nie zapisuje) i narzędzie agenta make_plan - POST tylko z powodu body.
                        .requestMatchers(HttpMethod.POST, "/api/plans", "/api/plans/adjust", "/api/plans/text", "/api/agent/plans").permitAll()
                        // Komunikacja miejska (OTP): bezstanowe wyszukiwanie tras, nic nie zapisuje (plan gościa jest w przeglądarce).
                        .requestMatchers(HttpMethod.GET, "/api/transit/status").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/transit/routes", "/api/transit/chain", "/api/agent/transit/route").permitAll()
                        // Publiczny, ale z limitem (SignedUrlRateLimiter) - chroni kredyty ElevenLabs.
                        .requestMatchers(HttpMethod.GET, "/api/elevenlabs/signed-url").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/google").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers("/error").permitAll() // strona błędów Springa
                        .anyRequest().denyAll())
                .build();
    }

    /** BCrypt (domyślny w delegującym enkoderze); prefiks {bcrypt} w hashu pozwala później zmienić algorytm. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * CORS dotyczy tylko przeglądarki (frontend). Webhooki ElevenLabs to wywołania serwer-serwer
     * i CORS ich nie dotyczy - NIE dodawaj "*" do listy adresów.
     * Retry-After jest wystawiony, żeby frontend mógł go odczytać przy 429.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private static RequestMatcher matchers(String... patterns) {
        PathPatternRequestMatcher.Builder builder = PathPatternRequestMatcher.withDefaults();
        List<RequestMatcher> list = Arrays.stream(patterns)
                .map(pattern -> (RequestMatcher) builder.matcher(pattern))
                .toList();
        return new OrRequestMatcher(list);
    }
}
