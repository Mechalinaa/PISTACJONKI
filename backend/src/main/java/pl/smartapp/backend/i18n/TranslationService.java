package pl.smartapp.backend.i18n;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tłumaczenie treści DYNAMICZNYCH (opisy wydarzeń ze źródeł, teksty planu dnia) na język interfejsu.
 *
 * Zasady:
 *  - Dane źródłowe nigdy nie są zmieniane – tłumaczymy tylko odpowiedź (prezentację).
 *  - Każdy tekst tłumaczymy raz: cache w pamięci + tabela content_translations (klucz: SHA-256 tekstu + język).
 *  - PL (domyślny) = zawsze oryginał, bez żadnej pracy.
 *  - Brak tłumacza (klucza API) albo błąd = oryginał. Interfejs dalej działa.
 *
 * Dwa tryby:
 *  - {@link #translate} – synchronicznie (szczegóły wydarzenia, „Mój dzień”, teksty planu: kilka-kilkanaście tekstów),
 *  - {@link #cachedOrSchedule} – tylko to, co już jest w cache; brakujące idą do tłumaczenia w tle
 *    (lista GET /api/events może mieć setki opisów – nie blokujemy jej na wywołania modelu).
 */
@Slf4j
@Service
public class TranslationService {

    /** Ile tekstów w jednym wywołaniu modelu. */
    private static final int BATCH = 20;
    /** Teksty dłuższe niż limit zostają w oryginale (zabezpieczenie kosztów i endpointu /api/translations). */
    static final int MAX_TEXT_LENGTH = 8000;

    private final ContentTranslator translator;
    private final JdbcClient jdbc;
    private final Map<String, String> memory = new ConcurrentHashMap<>();
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final ExecutorService background = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "content-translation");
        thread.setDaemon(true);
        return thread;
    });

    TranslationService(ContentTranslator translator, JdbcClient jdbc) {
        this.translator = translator;
        this.jdbc = jdbc;
    }

    public boolean enabled() {
        return translator.enabled();
    }

    /** Tłumaczenia dla tekstów (klucz = tekst źródłowy). Brak w mapie = zostaje oryginał. */
    public Map<String, String> translate(Collection<String> texts, ContentLanguage target) {
        Map<String, String> found = cached(texts, target);
        if (target == ContentLanguage.PL || !translator.enabled()) {
            return found;
        }
        List<String> missing = translatable(texts).stream().filter(text -> !found.containsKey(text)).toList();
        found.putAll(callAndStore(missing, target));
        return found;
    }

    /** Tylko gotowe tłumaczenia; brakujące tłumaczymy w tle (będą przy następnym żądaniu). */
    public Map<String, String> cachedOrSchedule(Collection<String> texts, ContentLanguage target) {
        Map<String, String> found = cached(texts, target);
        if (target != ContentLanguage.PL && translator.enabled()) {
            List<String> missing = translatable(texts).stream()
                    .filter(text -> !found.containsKey(text))
                    .filter(text -> pending.add(key(text, target)))
                    .toList();
            if (!missing.isEmpty()) {
                background.submit(() -> {
                    try {
                        callAndStore(missing, target);
                    } finally {
                        missing.forEach(text -> pending.remove(key(text, target)));
                    }
                });
            }
        }
        return found;
    }

    /** Tłumaczenie w tle bez czekania (rozgrzewka cache przy starcie). */
    public void schedule(Collection<String> texts, ContentLanguage target) {
        cachedOrSchedule(texts, target);
    }

    // ------------------------------------------------------------------ cache

    private Map<String, String> cached(Collection<String> texts, ContentLanguage target) {
        Map<String, String> result = new LinkedHashMap<>();
        if (target == ContentLanguage.PL) {
            return result;
        }
        Map<String, String> byHash = new LinkedHashMap<>();
        for (String text : translatable(texts)) {
            String hit = memory.get(key(text, target));
            if (hit != null) {
                result.put(text, hit);
            } else {
                byHash.put(hash(text), text);
            }
        }
        if (!byHash.isEmpty()) {
            try {
                jdbc.sql("SELECT source_hash, translated FROM content_translations "
                                + "WHERE target_lang = :lang AND source_hash IN (:hashes)")
                        .param("lang", target.code())
                        .param("hashes", byHash.keySet())
                        .query((rs, row) -> Map.entry(rs.getString(1), rs.getString(2)))
                        .list()
                        .forEach(entry -> {
                            String text = byHash.get(entry.getKey());
                            if (text != null) {
                                memory.put(key(text, target), entry.getValue());
                                result.put(text, entry.getValue());
                            }
                        });
            } catch (RuntimeException e) {
                log.warn("Odczyt cache tłumaczeń nie powiódł się: {}", e.toString());
            }
        }
        return result;
    }

    private Map<String, String> callAndStore(List<String> texts, ContentLanguage target) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int from = 0; from < texts.size(); from += BATCH) {
            List<String> batch = texts.subList(from, Math.min(texts.size(), from + BATCH));
            List<String> translated = translator.translate(batch, target);
            for (int i = 0; i < batch.size(); i++) {
                String value = i < translated.size() ? translated.get(i) : null;
                if (value == null) {
                    continue;
                }
                String source = batch.get(i);
                result.put(source, value);
                memory.put(key(source, target), value);
                store(source, target, value);
            }
        }
        return result;
    }

    private void store(String source, ContentLanguage target, String translated) {
        try {
            jdbc.sql("INSERT INTO content_translations (source_hash, target_lang, translated) "
                            + "VALUES (:hash, :lang, :translated) ON CONFLICT (source_hash, target_lang) DO NOTHING")
                    .param("hash", hash(source))
                    .param("lang", target.code())
                    .param("translated", translated)
                    .update();
        } catch (RuntimeException e) {
            log.warn("Zapis tłumaczenia do cache nie powiódł się: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ pomocnicze

    /** Bez pustych, bez powtórzeń, bez tekstów, w których nie ma czego tłumaczyć (same liczby/znaki). */
    private static List<String> translatable(Collection<String> texts) {
        Set<String> unique = new LinkedHashSet<>();
        for (String text : texts) {
            if (text != null && !text.isBlank() && text.length() <= MAX_TEXT_LENGTH
                    && text.codePoints().anyMatch(Character::isLetter)) {
                unique.add(text);
            }
        }
        return new ArrayList<>(unique);
    }

    private static String key(String text, ContentLanguage target) {
        return target.code() + ':' + text;
    }

    static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @PreDestroy
    void shutdown() {
        background.shutdownNow();
    }
}
