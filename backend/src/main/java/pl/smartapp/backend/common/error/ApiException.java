package pl.smartapp.backend.common.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.util.Map;

/**
 * Wyjątek biznesowy, który Spring sam zamienia na ProblemDetail (RFC 9457) - jak EventNotFoundException.
 *
 * Opcjonalne pole "code" to stabilny, maszynowy identyfikator błędu dla frontendu i agenta głosowego
 * (np. HEALTH_DATA_CONSENT_REQUIRED -> pokaż checkbox zgody). "detail" jest dla człowieka i może się zmieniać.
 */
public class ApiException extends ErrorResponseException {

    private ApiException(HttpStatus status, String detail, String code, Map<String, Object> properties) {
        super(status, problem(status, detail, code, properties), null);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, String code, Map<String, Object> properties) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        if (code != null) {
            problem.setProperty("code", code);
        }
        properties.forEach(problem::setProperty);
        return problem;
    }

    public static ApiException of(HttpStatus status, String code, String detail) {
        return new ApiException(status, detail, code, Map.of());
    }

    public static ApiException of(HttpStatus status, String code, String detail, Map<String, Object> properties) {
        return new ApiException(status, detail, code, properties);
    }

    /** 404 także dla zasobów, które istnieją, ale są cudze - nie zdradzamy, że istnieją. */
    public static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, detail, "NOT_FOUND", Map.of());
    }

    /** 403 tylko tam, gdzie użytkownik i tak widzi zasób (np. członek grupy próbuje zmienić jej nazwę). */
    public static ApiException forbidden(String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, detail, "FORBIDDEN", Map.of());
    }

    public static ApiException unauthorized(String code, String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, detail, code, Map.of());
    }

    public static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, detail, code, Map.of());
    }

    public static ApiException badRequest(String code, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, detail, code, Map.of());
    }
}
