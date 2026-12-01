package pl.smartapp.backend.events;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * ErrorResponseException to wyjątek Springa, który "wie", jak zamienić się w odpowiedź HTTP:
 * status 404 + treść w formacie ProblemDetail (RFC 9457). Nie potrzebuje osobnego handlera.
 */
public class EventNotFoundException extends ErrorResponseException {

    public EventNotFoundException(String id) {
        super(HttpStatus.NOT_FOUND,
                ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Nie znaleziono wydarzenia o id: " + id),
                null);
    }
}
