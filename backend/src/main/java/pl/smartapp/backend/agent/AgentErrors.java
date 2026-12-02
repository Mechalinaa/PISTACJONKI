package pl.smartapp.backend.agent;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import pl.smartapp.backend.common.error.ApiException;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Błędy 400 narzędzi agenta w języku rozmówcy. Parsery rzucają polskie zdania (te same co dotąd); tutaj rozpoznajemy
 * nasz szablon (klucze ERR_* w {@link AgentText}) i podmieniamy detail. Kod błędu (code) i pozostałe pola zostają.
 * PL albo nierozpoznane zdanie (np. walidacja plannera) -> bez zmian.
 */
final class AgentErrors {

    private static final List<AgentText> TEMPLATES = Arrays.stream(AgentText.values())
            .filter(key -> key.name().startsWith("ERR_")).toList();

    private AgentErrors() {
    }

    static <T> T localized(ReplyLang lang, Supplier<T> action) {
        try {
            return action.get();
        } catch (ApiException e) {
            throw localize(e, lang);
        }
    }

    static ApiException localize(ApiException e, ReplyLang lang) {
        ProblemDetail body = e.getBody();
        String detail = body.getDetail();
        String translated = AgentText.translate(detail, lang, TEMPLATES);
        if (lang == ReplyLang.PL || detail == null || translated.equals(detail)) {
            return e;
        }
        Map<String, Object> properties = new LinkedHashMap<>(body.getProperties() == null ? Map.of() : body.getProperties());
        Object code = properties.remove("code");
        return ApiException.of(HttpStatus.valueOf(body.getStatus()), code == null ? null : code.toString(), translated, properties);
    }
}
