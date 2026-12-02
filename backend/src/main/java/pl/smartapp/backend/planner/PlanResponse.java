package pl.smartapp.backend.planner;

import pl.smartapp.backend.weather.WeatherInfo;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Odpowiedź POST /api/plans i /api/plans/adjust. Opis pól z przykładami: docs/PLANS_API.md.
 *
 * @param message     jedno zdanie podsumowania; przy pustym planie - co poluzować
 * @param items       harmonogram w kolejności czasu (event / travel / break)
 * @param planB       zamienniki per wydarzenie + wariant pod dachem przy ryzyku deszczu
 * @param weather     prognoza w oknie planu; null = brak prognozy (wyłączona, awaria, dzień poza zakresem)
 * @param stats       ilu kandydatów i dlaczego odpadli
 * @param request     znormalizowane żądanie - klient zmienia je i wysyła ponownie (planner jest bezstanowy)
 * @param adjustments gotowe polecenia do przycisków UI (POST /api/plans/adjust)
 * @param note        przypomnienie, co jest szacunkiem
 * @param personalizedFor imiona osób, dla których dopasowano plan ("Plan dla: ..."); null = plan anonimowy
 */
public record PlanResponse(
        String message,
        List<PlanItem> items,
        PlanB planB,
        WeatherInfo weather,
        PlanStats stats,
        PlanRequest request,
        List<Adjustment> adjustments,
        String note,
        List<String> personalizedFor
) {

    public static final String NOTE = "Czasy dojazdu (travel), długości wydarzeń z endEstimated=true i wizyty "
            + "z flexible=true to szacunki. Godziny, ceny i udogodnienia pochodzą wyłącznie ze źródeł (url); "
            + "null = źródło nie podaje.";

    /**
     * @param replacements zamienniki dla każdego wydarzenia, dla którego coś pasuje w tym samym czasie
     * @param rainVariant  pełny plan pod dachem przy ryzyku deszczu; null, gdy nie ma ryzyka albo plan już jest pod dachem
     */
    public record PlanB(List<Replacement> replacements, RainVariant rainVariant) {
    }

    public record Replacement(String forEventId, List<Alternative> alternatives) {
    }

    /** Zamiennik mieszczący się w tym samym miejscu planu (z dojazdem i buforem). */
    public record Alternative(
            String eventId,
            String title,
            OffsetDateTime start,
            OffsetDateTime end,
            boolean endEstimated,
            String venueName,
            String price,
            Boolean indoor,
            String url,
            String why
    ) {
    }

    /**
     * @param indoorConfirmed true = tylko wydarzenia z indoor=true w źródle; false = takich nie było,
     *                        są wydarzenia NIEpotwierdzone jako plenerowe (z ostrzeżeniem "brak danych, czy pod dachem")
     */
    public record RainVariant(String reason, boolean indoorConfirmed, List<PlanItem> items) {
    }

    /**
     * @param candidates wydarzenia z bazy trwające w oknie planu
     * @param eligible   kandydaci po odrzuceniach (mogli trafić do planu)
     * @param scheduled  wydarzenia w planie
     * @param rejected   powód -> liczba, np. noCoordinates: 12, unknownTime: 4 (tylko niezerowe)
     * @param truncated  true = w oknie było więcej wydarzeń niż limit pobrania (500)
     */
    public record PlanStats(int candidates, int eligible, int scheduled, Map<String, Integer> rejected, boolean truncated) {

        public PlanStats withTruncated(boolean value) {
            return new PlanStats(candidates, eligible, scheduled, rejected, value);
        }
    }

    /** Przycisk UI: label do pokazania, command do wysłania w /api/plans/adjust. eventId - gdy dotyczy jednego wydarzenia. */
    public record Adjustment(String label, String command, String eventId) {
    }
}
