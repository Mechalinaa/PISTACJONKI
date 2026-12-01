package pl.smartapp.backend.agent;

import tools.jackson.databind.JsonNode;

/**
 * Body POST /api/agent/plans (narzędzie make_plan). Płaskie i tolerancyjne, bo wypełnia je model językowy:
 *  - wartości proste jako tekst ("18", "18:30", "tomorrow", "50") - parsujemy sami i w razie błędu oddajemy zdanie dla modelu,
 *  - listy (interests, needs, excludeEventIds, lang) jako tekst po przecinku ALBO tablica JSON.
 * Wszystko opcjonalne. Opis parametrów: docs/ELEVENLABS_AGENT.md §2.4.
 *
 * @param command polecenie zmiany ("bliżej", "bez wieczoru", ...) stosowane do pozostałych parametrów
 */
record AgentPlanParams(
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
        String command
) {

    static AgentPlanParams empty() {
        return new AgentPlanParams(null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }
}
