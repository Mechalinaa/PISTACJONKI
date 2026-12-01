package pl.smartapp.backend.events.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.events.ImportBatch;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * Czyta body importu z limitem rozmiaru i zamienia je na ImportBatch.
 *
 * Czytamy strumień sami (zamiast @RequestBody), bo:
 *  - limit musi działać także bez nagłówka Content-Length (transfer chunked) - wtedy filtr w
 *    AdminSecurityConfig nie zna rozmiaru z góry;
 *  - błędy samej paczki chcemy zwrócić jako czytelne 400 z listą pól, a nie ogólny komunikat konwertera.
 */
@Component
class ImportRequestReader {

    private final JsonMapper jsonMapper;
    private final long maxBytes;

    ImportRequestReader(JsonMapper jsonMapper, @Value("${app.import.max-body-size}") DataSize maxBodySize) {
        this.jsonMapper = jsonMapper;
        this.maxBytes = maxBodySize.toBytes();
    }

    ImportBatch read(InputStream body) throws IOException {
        byte[] bytes = body.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
        if (bytes.length > maxBytes) {
            throw ApiException.of(HttpStatus.CONTENT_TOO_LARGE, "IMPORT_TOO_LARGE",
                    "Body importu przekracza limit " + DataSize.ofBytes(maxBytes).toMegabytes() + " MB. "
                            + "Podziel paczkę na mniejsze zakresy dat.");
        }

        JsonNode root;
        try {
            root = jsonMapper.readTree(bytes);
        } catch (JacksonException e) {
            throw ApiException.badRequest("INVALID_IMPORT_BODY", "Body importu nie jest poprawnym JSON-em.");
        }

        try {
            return ImportBatch.parse(root);
        } catch (ImportBatch.InvalidBatchException e) {
            throw ApiException.of(HttpStatus.BAD_REQUEST, "INVALID_IMPORT_BODY",
                    "Niepoprawna paczka importu - oczekiwano { source, fetchedAt, range: { from, to }, events: [...] }.",
                    Map.of("errors", e.errors()));
        }
    }
}
