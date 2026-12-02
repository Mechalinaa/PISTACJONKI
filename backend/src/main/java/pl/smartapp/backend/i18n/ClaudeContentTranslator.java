package pl.smartapp.backend.i18n;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tłumaczenie przez Claude API (oficjalne SDK anthropic-java).
 *
 * - Paczka tekstów = jedno wywołanie: każdy tekst w znaczniku {@code <t id="N">}, odpowiedź w tych samych znacznikach
 *   (bez JSON-a – opisy ze stron zawierają cudzysłowy, nawiasy i nowe linie).
 * - Prompt pilnuje zasady z zadania: nazwy własne (wydarzenia, miejsca, instytucje, ulice, dzielnice, osoby,
 *   „GdańskSięDzieje”) zostają w oryginale; tłumaczymy tylko treść opisową.
 * - Błąd API, limit, odmowa modelu -> null na pozycjach = pokazujemy oryginał (aplikacja działa dalej).
 * - Klucz tylko w backendzie (ANTHROPIC_API_KEY), nigdy we frontendzie i w logach.
 */
@Slf4j
@Component
class ClaudeContentTranslator implements ContentTranslator {

    private static final Pattern ITEM = Pattern.compile("<t id=\"(\\d+)\">(.*?)</t>", Pattern.DOTALL);

    private static final String SYSTEM = """
            You translate short texts from a city events app for Gdańsk (Poland) into %s.
            Each input text is wrapped in <t id="N">…</t>. Return every text translated, wrapped in the same tag with
            the same id, in the same order, and nothing else (no comments, no extra text).
            Rules:
            - Translate descriptive content naturally and faithfully; do not summarise, shorten or add information.
            - Do NOT translate proper names: titles of events, names of venues, institutions, organisers, attractions,
              streets, districts and people stay exactly as written (e.g. "Europejskie Centrum Solidarności",
              "Stary Maneż", "ul. Długa", "Wrzeszcz"). The app name "GdańskSięDzieje" never changes.
            - Keep numbers, prices, dates, times, URLs, e-mail addresses and phone numbers unchanged.
            - Keep line breaks. If a text is already in %s, return it unchanged.
            """;

    private final AnthropicClient client;
    private final String model;

    ClaudeContentTranslator(@Value("${app.translation.api-key:}") String apiKey,
                            @Value("${app.translation.model:claude-opus-5-5}") String model) {
        this.model = model;
        this.client = apiKey == null || apiKey.isBlank()
                ? null
                : AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofSeconds(90)).build();
        if (client == null) {
            log.info("Tłumaczenie treści wyłączone (brak ANTHROPIC_API_KEY) – wersja EN pokaże opisy w oryginale.");
        }
    }

    /** Żądanie do Messages API (osobno – sprawdzane w teście bez sieci). */
    MessageCreateParams params(List<String> texts, ContentLanguage target) {
        String languageName = target == ContentLanguage.EN ? "English" : "Polish";
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < texts.size(); i++) {
            input.append("<t id=\"").append(i).append("\">").append(texts.get(i)).append("</t>\n");
        }
        return MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .system(SYSTEM.formatted(languageName, languageName))
                // Proste tłumaczenie – niski wysiłek wystarcza (szybciej i taniej)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                .addUserMessage(input.toString())
                .build();
    }

    /** Odpowiedź modelu -> tłumaczenia wg id znacznika <t>. */
    static String[] parse(String text, int size) {
        String[] result = new String[size];
        Matcher matcher = ITEM.matcher(text);
        while (matcher.find()) {
            int id = Integer.parseInt(matcher.group(1));
            String translated = matcher.group(2).strip();
            if (id >= 0 && id < size && !translated.isEmpty()) {
                result[id] = translated;
            }
        }
        return result;
    }

    @Override
    public boolean enabled() {
        return client != null;
    }

    @Override
    public List<String> translate(List<String> texts, ContentLanguage target) {
        String[] result = new String[texts.size()];
        if (client == null || texts.isEmpty() || target == ContentLanguage.PL) {
            return Arrays.asList(result);
        }
        try {
            MessageCreateParams params = params(texts, target);
            Message response = client.messages().create(params);
            if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
                log.warn("Model odmówił tłumaczenia paczki ({} tekstów) – zostają oryginały.", texts.size());
                return Arrays.asList(result);
            }
            String text = response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(block -> block.text())
                    .collect(Collectors.joining());
            String[] parsed = parse(text, texts.size());
            System.arraycopy(parsed, 0, result, 0, parsed.length);
        } catch (RuntimeException e) {
            // Treść błędu SDK nie zawiera klucza; logujemy tylko typ i komunikat.
            log.warn("Tłumaczenie paczki ({} tekstów) nie powiodło się: {}", texts.size(), e.toString());
        }
        return new ArrayList<>(Arrays.asList(result));
    }
}
