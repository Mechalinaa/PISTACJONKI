package pl.smartapp.backend.transit;

/** OTP nie odpowiada, zwrócił błąd serwera albo jest wyłączony w konfiguracji -> 503 TRANSIT_UNAVAILABLE. */
public class TransitUnavailableException extends RuntimeException {

    public TransitUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public TransitUnavailableException(String message) {
        super(message);
    }
}
