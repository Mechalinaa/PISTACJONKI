package pl.smartapp.backend.agent;

import java.math.BigDecimal;
import java.util.List;

/**
 * Odpowiedzi narzędzi agenta głosowego. Celowo płaskie i krótkie: każde pole to gotowy tekst
 * do przeczytania, więc model nie musi niczego przeliczać ani tłumaczyć z formatu ISO.
 * Wszystkie klucze są zawsze obecne (null = nie dotyczy, np. brak punktu startu -> distanceKm: null).
 */
final class AgentDtos {

    private AgentDtos() {
    }

    /** Parametry, z jakimi faktycznie szukaliśmy - agent może je powtórzyć ("szukam dziś od 14:20 na Zaspie"). */
    record QueryEcho(
            String date,
            String day,
            String from,
            String to,
            String start,
            Double radiusKm,
            List<String> categories,
            BigDecimal maxPrice,
            Boolean free,
            Boolean indoor,
            String audience,
            List<String> lang
    ) {
    }

    record AgentEvent(
            String id,
            String title,
            String when,
            boolean timeKnown,
            String place,
            String district,
            Double distanceKm,
            String price,
            String category,
            String indoor,
            String accessibility,
            String registration,
            String booking,
            String url
    ) {
    }

    record SearchResponse(
            QueryEcho query,
            int count,
            int totalFound,
            List<AgentEvent> events,
            List<String> didYouMean,
            String note
    ) {
    }

    record EventDetails(
            String id,
            String title,
            String when,
            boolean timeKnown,
            String place,
            String district,
            String price,
            String priceSourceText,
            String category,
            String indoor,
            String accessibility,
            String registration,
            String forWhom,
            String languages,
            String organizer,
            String description,
            String booking,
            String url,
            String source,
            String note
    ) {
    }
}
