package pl.smartapp.backend.i18n;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Po starcie (gdy tłumacz jest skonfigurowany) tłumaczymy w tle opisy NADCHODZĄCYCH wydarzeń na angielski,
 * żeby lista GET /api/events w wersji EN od razu miała opisy po angielsku. Teksty już przetłumaczone
 * (tabela content_translations) są pomijane, więc kolejne starty nic nie kosztują.
 * Wyłączenie: app.translation.warmup=false.
 */
@Slf4j
@Component
class TranslationWarmup {

    private final TranslationService translations;
    private final JdbcClient jdbc;
    private final boolean enabled;

    TranslationWarmup(TranslationService translations, JdbcClient jdbc,
                      @Value("${app.translation.warmup:true}") boolean enabled) {
        this.translations = translations;
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void warmUp() {
        if (!enabled || !translations.enabled()) {
            return;
        }
        try {
            List<String> texts = new ArrayList<>();
            jdbc.sql("""
                            SELECT description, price_raw, source_category FROM events
                            WHERE duplicate_of IS NULL AND COALESCE(end_at, start_at) >= now()
                            ORDER BY start_at
                            """)
                    .query((rs, row) -> List.of(nullToEmpty(rs.getString(1)), nullToEmpty(rs.getString(2)),
                            nullToEmpty(rs.getString(3))))
                    .list()
                    .forEach(texts::addAll);
            log.info("Tłumaczenie w tle: {} tekstów nadchodzących wydarzeń (EN), pomijamy już przetłumaczone.", texts.size());
            translations.schedule(texts, ContentLanguage.EN);
        } catch (RuntimeException e) {
            log.warn("Rozgrzewka tłumaczeń nie powiodła się: {}", e.toString());
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
