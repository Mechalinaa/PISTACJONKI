package pl.smartapp.backend.events.admin;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import org.springframework.web.ErrorResponseException;
import pl.smartapp.backend.events.ImportBatch;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Czytanie body importu: limit także bez Content-Length (chunked), 400 dla złej paczki. */
class ImportRequestReaderTest {

    private final ImportRequestReader reader = new ImportRequestReader(JsonMapper.builder().build(), DataSize.ofBytes(200));

    @Test
    void readsBatchAndIgnoresUnknownFields() throws Exception {
        ImportBatch batch = reader.read(stream("""
                {"source":"gak","fetchedAt":"2026-12-01T12:00:00+01:00",
                 "range":{"from":"2026-12-01","to":"2026-12-08"},"events":[{}],"meta":{"complete":true}}"""));
        assertThat(batch.source()).isEqualTo("gak");
        assertThat(batch.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(batch.to()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(batch.events()).hasSize(1);
    }

    @Test
    void bodyOverLimitIs413EvenWithoutContentLength() {
        assertThatThrownBy(() -> reader.read(stream("{\"x\":\"" + "a".repeat(300) + "\"}")))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(413));
    }

    @Test
    void missingFieldsAre400WithList() {
        assertThatThrownBy(() -> reader.read(stream("{\"events\":5}")))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(400);
                    assertThat(e.getBody().getProperties().get("errors").toString())
                            .contains("source", "fetchedAt", "range", "events");
                });
    }

    @Test
    void notJsonIs400() {
        assertThatThrownBy(() -> reader.read(stream("nie json")))
                .isInstanceOfSatisfying(ErrorResponseException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
