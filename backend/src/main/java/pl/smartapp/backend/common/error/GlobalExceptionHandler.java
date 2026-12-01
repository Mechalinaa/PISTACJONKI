package pl.smartapp.backend.common.error;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;

/**
 * Jeden format błędów dla całego API: ProblemDetail (RFC 9457), np.
 * {"type":"about:blank","title":"Bad Request","status":400,"detail":"...","errors":["maxPrice: ..."]}
 *
 * ResponseEntityExceptionHandler (z Springa) obsługuje już standardowe wyjątki MVC
 * (zły typ parametru, 404 dla nieznanej ścieżki, ErrorResponseException...). Tu tylko:
 *  - dokładamy listę pól z błędami walidacji,
 *  - zamieniamy nieoczekiwane wyjątki na 500 bez ujawniania szczegółów.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Nieprawidłowe parametry zapytania");
        problem.setProperty("errors", describe(ex));
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Nieoczekiwany błąd", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Wewnętrzny błąd serwera");
    }

    private static List<String> describe(MethodArgumentNotValidException ex) {
        return ex.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError fieldError
                        ? fieldError.getField() + ": " + messageOf(fieldError)
                        : error.getDefaultMessage())
                .toList();
    }

    /** Błąd konwersji (np. category=xyz) ma techniczny komunikat - zamieniamy na czytelny. */
    private static String messageOf(FieldError error) {
        return error.isBindingFailure()
                ? "nieprawidłowa wartość '" + error.getRejectedValue() + "'"
                : error.getDefaultMessage();
    }
}
