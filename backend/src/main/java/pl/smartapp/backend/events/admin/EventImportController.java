package pl.smartapp.backend.events.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.events.EventImportService;
import pl.smartapp.backend.events.EventImportService.ImportResult;
import pl.smartapp.backend.events.EventImportService.Mode;

import java.io.IOException;

/**
 * POST /api/admin/events/import - wysyła tu paczki scraper (python -m scrapers.gak ... --push).
 * Kontrakt: docs/BACKEND_EVENTS_SPEC.md §2.
 *
 * Autoryzację (X-Import-Token), 503 przy wyłączonym imporcie i szybkie 413 po Content-Length
 * robi osobny łańcuch bezpieczeństwa dla /api/admin/** (common/config/AdminSecurityConfig) - zanim żądanie tu dotrze.
 */
@RestController
class EventImportController {

    private final ImportRequestReader reader;
    private final EventImportService importService;

    EventImportController(ImportRequestReader reader, EventImportService importService) {
        this.reader = reader;
        this.importService = importService;
    }

    /**
     * 200 {source, inserted, updated, removed, rejected[]}; 400 zła paczka; 409 pusta paczka skasowałaby dane
     * (?allowEmpty=true wymusza); 413 za duże body.
     */
    @PostMapping("/api/admin/events/import")
    ImportResult importEvents(HttpServletRequest request,
                              @RequestParam(defaultValue = "false") boolean allowEmpty) throws IOException {
        return importService.importBatch(reader.read(request.getInputStream()), Mode.api(allowEmpty));
    }
}
