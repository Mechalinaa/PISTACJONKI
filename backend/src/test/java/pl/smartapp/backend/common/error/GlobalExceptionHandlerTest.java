package pl.smartapp.backend.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;

import static org.assertj.core.api.Assertions.assertThat;

/** Niedostępna baza = 503 DATABASE_UNAVAILABLE, bez szczegółów połączenia w odpowiedzi. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void databaseOutageIsServiceUnavailable() {
        for (Exception ex : new Exception[] {
                new CannotCreateTransactionException("Could not open JPA EntityManager: jdbc:postgresql://db:5432"),
                new DataAccessResourceFailureException("Connection refused: db:5432")}) {
            ProblemDetail problem = handler.handleDatabaseUnavailable(ex);
            assertThat(problem.getStatus()).isEqualTo(503);
            assertThat(problem.getProperties()).containsEntry("code", "DATABASE_UNAVAILABLE");
            assertThat(problem.getDetail()).doesNotContain("5432").doesNotContain("postgresql");
        }
    }
}
