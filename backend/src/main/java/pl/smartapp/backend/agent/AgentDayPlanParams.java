package pl.smartapp.backend.agent;

import tools.jackson.databind.JsonNode;

/**
 * Body POST /api/agent/day-plans/generate (narzędzie generate_day_plan). Te same pola co make_plan
 * (AgentPlanParams) oraz:
 *
 * @param planId id planu z poprzedniej odpowiedzi – przy zmianie planu („zacznij dwie godziny później”,
 *               „bez wieczornego wydarzenia”): parametry tamtego planu są bazą, a pola podane teraz je nadpisują
 * @param notes  dodatkowe informacje z rozmowy (wolny tekst) – zapisujemy w podsumowaniu planu, NIE interpretujemy
 */
record AgentDayPlanParams(
        String planId,
        String notes,
        String district,
        String lat,
        String lng,
        String date,
        String fromHour,
        String toHour,
        String budget,
        JsonNode interests,
        JsonNode needs,
        JsonNode excludeEventIds,
        JsonNode lang,
        String audience,
        String maxDistanceKm,
        String maxEvents,
        String indoor,
        String command,
        String replyLang
) {
}
