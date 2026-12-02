package pl.smartapp.backend.i18n;

import com.anthropic.models.messages.MessageCreateParams;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Bez sieci: budowa żądania i odczyt odpowiedzi w znacznikach <t id="N">. */
class ClaudeContentTranslatorTest {

    @Test
    void withoutApiKeyTranslationIsDisabledAndReturnsNoTranslations() {
        ClaudeContentTranslator translator = new ClaudeContentTranslator("", "claude-opus-5-5");

        assertThat(translator.enabled()).isFalse();
        assertThat(translator.translate(List.of("Koncert"), ContentLanguage.EN)).containsExactly((String) null);
    }

    @Test
    void requestWrapsEveryTextInIdTagAndKeepsProperNameRules() {
        ClaudeContentTranslator translator = new ClaudeContentTranslator("test-key", "claude-opus-5-5");

        MessageCreateParams params = translator.params(List.of("Zapraszamy na koncert", "Wstęp wolny"), ContentLanguage.EN);

        assertThat(params.model().asString()).isEqualTo("claude-opus-5-5");
        assertThat(params.messages().getFirst().content().toString())
                .contains("<t id=\"0\">Zapraszamy na koncert</t>")
                .contains("<t id=\"1\">Wstęp wolny</t>");
        assertThat(params.system().orElseThrow().toString())
                .contains("English")
                .contains("Do NOT translate proper names")
                .contains("GdańskSięDzieje");
    }

    @Test
    void parsesTranslationsByIdAndLeavesMissingAsNull() {
        String response = """
                <t id="1">Free entry</t>
                <t id="0">We invite you to a concert at Stary Maneż</t>
                """;

        String[] parsed = ClaudeContentTranslator.parse(response, 3);

        assertThat(parsed).containsExactly("We invite you to a concert at Stary Maneż", "Free entry", null);
    }
}
