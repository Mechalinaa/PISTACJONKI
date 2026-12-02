package pl.smartapp.backend.agent;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.agent.AgentDtos.EventDetails;
import pl.smartapp.backend.agent.AgentDtos.SearchResponse;

/**
 * Narzędzia (server tools / webhooki) agenta głosowego ElevenLabs. Publiczne, tylko odczyt.
 * Opis parametrów i gotowe definicje narzędzi: docs/ELEVENLABS_AGENT.md.
 *
 * Pełny obiekt z GET /api/events jest za duży do rozmowy głosowej (dłuższa odpowiedź = większe ryzyko,
 * że model coś przekręci), więc tu zwracamy krótkie, gotowe do przeczytania teksty z tych samych danych.
 */
@RestController
@RequestMapping("/api/agent/events")
class AgentController {

    private final AgentEventService service;

    AgentController(AgentEventService service) {
        this.service = service;
    }

    /** GET /api/agent/events/search?date=today&fromHour=12&district=Zaspa&categories=koncert&free=true&replyLang=uk */
    @GetMapping("/search")
    SearchResponse search(AgentSearchParams params) {
        return service.search(params);
    }

    /**
     * replyLang = język naszych tekstów (pl domyślnie, en, uk). Tu wydarzenie nie ma filtra języka, więc przyjmujemy
     * też lang jako alias - model czasem tak nazwie parametr.
     */
    @GetMapping("/{id}")
    EventDetails details(@PathVariable String id,
                         @RequestParam(required = false) String replyLang,
                         @RequestParam(required = false) String lang) {
        return service.details(id, ReplyLang.parse(replyLang != null && !replyLang.isBlank() ? replyLang : lang));
    }
}
