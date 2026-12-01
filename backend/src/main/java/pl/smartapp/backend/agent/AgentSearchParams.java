package pl.smartapp.backend.agent;

/**
 * Surowe parametry GET /api/agent/events/search - wszystkie jako tekst i wszystkie opcjonalne.
 *
 * Tekst, a nie typy Javy, bo wypełnia je model językowy: wolimy sami sparsować "dziś", "18:30"
 * czy "koncert" i w razie błędu oddać zdanie, które model zrozumie, zamiast technicznego błędu konwersji.
 * Parsowanie i walidacja: AgentQueryParser.
 */
record AgentSearchParams(
        String date,
        String fromHour,
        String toHour,
        String district,
        String lat,
        String lng,
        String radiusKm,
        String maxPrice,
        String free,
        String categories,
        String audience,
        String indoor,
        String lang,
        String limit
) {

    static AgentSearchParams empty() {
        return new AgentSearchParams(null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
