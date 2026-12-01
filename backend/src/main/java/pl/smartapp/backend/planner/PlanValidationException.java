package pl.smartapp.backend.planner;

import java.util.Map;

/**
 * Błąd parametrów planu z czystej logiki plannera (bez Springa).
 * PlanService zamienia go na 400 ProblemDetail (ApiException) z polami code i properties.
 */
public class PlanValidationException extends RuntimeException {

    private final String code;
    private final Map<String, Object> properties;

    public PlanValidationException(String code, String detail) {
        this(code, detail, Map.of());
    }

    public PlanValidationException(String code, String detail, Map<String, Object> properties) {
        super(detail);
        this.code = code;
        this.properties = properties;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
