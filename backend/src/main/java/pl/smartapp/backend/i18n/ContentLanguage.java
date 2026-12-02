package pl.smartapp.backend.i18n;

import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

/**
 * Język interfejsu, w którym prezentujemy treści (PL / EN).
 *
 * Źródło: nagłówek Accept-Language żądania (frontend wysyła go przy KAŻDYM żądaniu; konfiguracja:
 * spring.web.locale-resolver=accept-header, spring.web.locale=pl). Brak nagłówka albo nieznany język = PL,
 * więc stare klienty i narzędzia agenta (bez nagłówka) dostają dokładnie to, co wcześniej.
 */
public enum ContentLanguage {
    PL("pl"), EN("en");

    private final String code;

    ContentLanguage(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** Język bieżącego żądania HTTP (poza żądaniem: PL). */
    public static ContentLanguage current() {
        return from(LocaleContextHolder.getLocale());
    }

    public static ContentLanguage from(Locale locale) {
        return locale != null && "en".equals(locale.getLanguage()) ? EN : PL;
    }
}
