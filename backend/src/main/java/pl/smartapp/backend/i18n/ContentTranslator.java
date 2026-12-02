package pl.smartapp.backend.i18n;

import java.util.List;

/**
 * Tłumacz treści ze źródeł (polski -> język docelowy). Implementacja: {@link ClaudeContentTranslator}.
 * Używany wyłącznie przez {@link TranslationService}, który dba o cache i o to, żeby nie tłumaczyć dwa razy.
 */
interface ContentTranslator {

    /** false = brak konfiguracji (np. klucza API) – treści zostają w oryginale. */
    boolean enabled();

    /**
     * @return tłumaczenia w tej samej kolejności co {@code texts}; null na pozycji = nie udało się przetłumaczyć
     *         (wtedy pokazujemy oryginał i spróbujemy ponownie przy następnym żądaniu).
     */
    List<String> translate(List<String> texts, ContentLanguage target);
}
