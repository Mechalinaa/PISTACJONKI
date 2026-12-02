package pl.smartapp.backend.agent;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Polecenia zmiany planu po ukraińsku -> polskie polecenia plannera; polskie i angielskie bez zmian. */
class AgentCommandsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ближче|bliżej",
            "Без вечора|bez wieczoru",
            "коротше|krócej",
            "дешевше|taniej",
            "безкоштовно|za darmo",
            "під дахом|pod dachem",
            "у приміщенні|pod dachem",
            "пізніше|później",
            "від 17|od 17",
            "з 17:30|od 17:30",
            "заміни gak-123|zamień gak-123",
            "без Koncert|bez Koncert",
            "bliżej|bliżej",
            "no evening|no evening",
            "swap gak-1|swap gak-1"})
    void mapsToPlannerCommand(String command, String expected) {
        assertThat(AgentCommands.toPolish(command)).isEqualTo(expected);
    }
}
