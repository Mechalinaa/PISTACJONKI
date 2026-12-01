package pl.smartapp.backend.common.ratelimit;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.time.Duration;

/**
 * 429 Too Many Requests jako ProblemDetail + nagłówek Retry-After (w sekundach).
 * ErrorResponseException przenosi nagłówki do odpowiedzi (GlobalExceptionHandler / ResponseEntityExceptionHandler),
 * więc nie potrzebujemy osobnego handlera.
 *
 * Pola: code (RATE_LIMITED albo DAILY_LIMIT_REACHED) i retryAfterSeconds - frontend może pokazać
 * "spróbuj za X minut" bez czytania nagłówka.
 */
public class RateLimitExceededException extends ErrorResponseException {

    public RateLimitExceededException(String code, String detail, Duration retryAfter) {
        super(HttpStatus.TOO_MANY_REQUESTS, problem(code, detail, seconds(retryAfter)), null);
        getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds(retryAfter)));
    }

    private static ProblemDetail problem(String code, String detail, long retryAfterSeconds) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, detail);
        problem.setProperty("code", code);
        problem.setProperty("retryAfterSeconds", retryAfterSeconds);
        return problem;
    }

    /** Zaokrąglamy w górę i co najmniej 1 s - "Retry-After: 0" zachęcałoby do natychmiastowego ponowienia. */
    private static long seconds(Duration retryAfter) {
        long millis = Math.max(retryAfter.toMillis(), 1);
        return Math.max(1, (millis + 999) / 1000);
    }
}
