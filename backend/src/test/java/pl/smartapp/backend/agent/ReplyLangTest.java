package pl.smartapp.backend.agent;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** replyLang wpisuje model językowy - przyjmujemy oczywiste warianty, a nieznane to polski bez błędu. */
class ReplyLangTest {

    @ParameterizedTest
    @ValueSource(strings = {"uk", "UK", "ua", "ukr", "ukrainian", "Ukrainian", "ukraiński", "po ukraińsku", "uk-UA", "uk_UA",
            "українська", "Українська", "укр"})
    void ukrainian(String value) {
        assertThat(ReplyLang.parse(value)).isEqualTo(ReplyLang.UK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "EN", "eng", "english", "English", "angielski", "po angielsku", "en-GB", "en_US", "англійська"})
    void english(String value) {
        assertThat(ReplyLang.parse(value)).isEqualTo(ReplyLang.EN);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"pl", "polski", "Polish", "польська", "  ", "de", "klingon", "xx-YY"})
    void polishByDefault(String value) {
        assertThat(ReplyLang.parse(value)).isEqualTo(ReplyLang.PL);
    }
}
