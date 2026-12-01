package pl.smartapp.backend.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Bezpieczeństwo:
 *  - bezstanowo (bez sesji i ciasteczek), więc CSRF nie jest potrzebne;
 *  - logowanie = JWT backendu w nagłówku Authorization: Bearer (resource server, dekoder HS256 w auth/JwtConfig);
 *  - aplikacja działa bez logowania: wydarzenia, słownik etykiet i endpointy logowania są publiczne;
 *    konto, profile, grupy, profil połączony i signed URL agenta głosowego wymagają tokenu;
 *  - /api/admin/** zablokowane - w etapie 2 dostanie autoryzację tokenem z .env;
 *  - wszystko, czego nie wymieniliśmy, jest zablokowane (bezpieczny domyślny stan).
 *
 * Uwaga dla frontendu: nieprawidłowy/wygasły token daje 401 także na endpointach publicznych
 * (resource server odrzuca go, zanim sprawdzi reguły) - po 401 trzeba usunąć token.
 */
@Configuration
public class SecurityConfig {

    private static final String[] AUTHENTICATED = {
            "/api/me", "/api/me/**", "/api/groups", "/api/groups/**", "/api/profiles/**",
            "/api/elevenlabs/**"};

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        ProblemDetailSecurityHandler unauthorized = ProblemDetailSecurityHandler.unauthorized();
        ProblemDetailSecurityHandler forbidden = ProblemDetailSecurityHandler.forbidden();
        // Brak tokenu: na endpointach wymagających logowania -> 401 (frontend pokaże logowanie),
        // na zablokowanych (admin, nieznane ścieżki) -> 403 jak dotąd.
        RequestMatcher authenticatedPaths = matchers(AUTHENTICATED);
        AuthenticationEntryPoint entryPoint = (request, response, ex) ->
                (authenticatedPaths.matches(request) ? unauthorized : forbidden).commence(request, response, ex);
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults()) // użyje beana CorsConfigurationSource poniżej
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(unauthorized))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(forbidden))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/admin/**").denyAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll() // preflight CORS
                        .requestMatchers("/api/events", "/api/events/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/labels").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/google").permitAll()
                        .requestMatchers(AUTHENTICATED).authenticated()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/error").permitAll() // strona błędów Springa
                        .anyRequest().denyAll())
                .build();
    }

    /** BCrypt (domyślny w delegującym enkoderze); prefiks {bcrypt} w hashu pozwala później zmienić algorytm. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));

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
