package pl.smartapp.backend.common.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Błędy z filtra bezpieczeństwa (przed kontrolerami) w tym samym formacie co reszta API: ProblemDetail.
 * GlobalExceptionHandler ich nie widzi, bo powstają przed DispatcherServletem.
 * Treść jest stała (bez danych z żądania), więc składamy JSON ręcznie - bez ryzyka wstrzyknięcia.
 */
final class ProblemDetailSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final HttpStatus status;
    private final String code;
    private final String detail;

    private ProblemDetailSecurityHandler(HttpStatus status, String code, String detail) {
        this.status = status;
        this.code = code;
        this.detail = detail;
    }

    /** 401: brak, wygasły lub nieprawidłowy token. Frontend usuwa wtedy token i pokazuje logowanie. */
    static ProblemDetailSecurityHandler unauthorized() {
        return new ProblemDetailSecurityHandler(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                "Wymagane zalogowanie (brak, nieprawidłowy lub wygasły token).");
    }

    /** 403: zasoby zablokowane niezależnie od logowania (np. /api/admin/**). */
    static ProblemDetailSecurityHandler forbidden() {
        return new ProblemDetailSecurityHandler(HttpStatus.FORBIDDEN, "FORBIDDEN", "Brak dostępu.");
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        write(response);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        write(response);
    }

    private void write(HttpServletResponse response) throws IOException {
        response.setStatus(status.value());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + detail + "\",\"code\":\"" + code + "\"}");
    }
}
