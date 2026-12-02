package pl.smartapp.backend.agent;

import pl.smartapp.backend.planner.MapPayload;

import java.math.BigDecimal;
import java.util.List;

/**
 * Odpowiedź narzędzia make_plan - zwięzła, do przeczytania na głos. Wszystkie teksty powstają z odpowiedzi
 * POST /api/plans (te same dane, te same źródła), nic nie jest dopisywane.
 */
final class AgentPlanDtos {

    private AgentPlanDtos() {
    }

    /**
     * @param spoken      2-4 zdania do przeczytania (dzień, punkty planu, pogoda, "dojazdy szacunkowe")
     * @param items       plan w skrócie: wydarzenia i przerwy
     * @param planB       jedno zdanie: wariant na deszcz albo zamienniki
     * @param weather     jedno zdanie o prognozie (albo "brak prognozy")
     * @param adjustments polecenia, które coś zmienią - do parametru command w kolejnym wywołaniu (w języku replyLang)
     * @param mapPayload  przekaż bez zmian do client toola showPlanOnMap
     * @param nextParams  parametry tego planu - przy zmianie wyślij je z powrotem razem z command
     * @param didYouMean  podpowiedzi przy nieznanej dzielnicy (wtedy planu nie ma)
     */
    record PlanResponse(
            String spoken,
            List<Item> items,
            String planB,
            String weather,
            List<String> adjustments,
            MapPayload mapPayload,
            NextParams nextParams,
            List<String> didYouMean,
            String note
    ) {
    }

    /**
     * @param type          event | break
     * @param time          "12:30–14:00"
     * @param travel        dojazd do tego punktu, np. "ok. 12 min komunikacją (szacunek)"; null = brak (pierwszy bez startu)
     * @param travelMinutes to samo w minutach (szacunek)
     * @param notes         ostrzeżenia ze źródła ("dostęp dla wózków: brak danych w źródle...")
     */
    record Item(
            String type,
            String time,
            String id,
            String title,
            String place,
            String price,
            String travel,
            Integer travelMinutes,
            String notes,
            String url,
            String booking
    ) {
    }

    /**
     * Parametry planu w tym samym płaskim formacie co wejście make_plan.
     *
     * @param lang      preferowane języki wydarzeń
     * @param replyLang język odpowiedzi (pl | en | uk) - przy zmianie planu odpowiedź zostaje w tym samym języku
     */
    record NextParams(
            String district,
            Double lat,
            Double lng,
            String date,
            String fromHour,
            String toHour,
            BigDecimal budget,
            String interests,
            String needs,
            String excludeEventIds,
            Double maxDistanceKm,
            Integer maxEvents,
            Boolean indoor,
            String lang,
            String audience,
            String replyLang
    ) {
    }
}
