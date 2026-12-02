package pl.smartapp.backend.transit;

import pl.smartapp.backend.events.GeoDistance;
import pl.smartapp.backend.transit.TransitModels.ChainLeg;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.LegStatus;
import pl.smartapp.backend.transit.TransitModels.PlannedRoute;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Planowanie łańcuchowe: start -> wydarzenie 1 -> wydarzenie 2 -> … tak, żeby zdążyć na każde. Czysta logika
 * (wyszukiwanie połączeń przychodzi z zewnątrz), więc da się ją przetestować bez OTP.
 *
 * Dla każdego wydarzenia:
 *  1. arrive-by: najpóźniejszy przyjazd = start - bufor; spośród wariantów, które odjeżdżają nie wcześniej niż
 *     koniec poprzedniego punktu (availableFrom), wybieramy ten z najpóźniejszym odjazdem (najmniej czekania);
 *  2. żaden nie pasuje -> szukamy najwcześniejszego odjazdu po końcu poprzedniego punktu: przyjazd przed startem
 *     = zdążysz „na styk” (ostrzeżenie), po starcie = LATE z liczbą minut spóźnienia;
 *  3. brak połączeń = NO_ROUTE, to samo miejsce (< 80 m) = SAME_PLACE, wydarzenie bez godziny = UNKNOWN_TIME.
 */
public final class ChainPlanner {

    static final double SAME_PLACE_KM = 0.08;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    /** Wyszukiwanie połączeń (w aplikacji: OtpClient::plan). */
    @FunctionalInterface
    public interface RouteSearch {
        OtpClient.Outcome plan(TransitPlace from, TransitPlace to, OffsetDateTime time, boolean arriveBy, int count);
    }

    /**
     * Punkt łańcucha.
     *
     * @param start         początek wydarzenia (null = nieznana godzina)
     * @param end           koniec (null = nieznany; wtedy kolejny dojazd liczymy od startu)
     * @param availableFrom najwcześniejszy możliwy odjazd do tego punktu (np. koniec posiłku przed nim);
     *                      null = koniec poprzedniego punktu
     */
    public record Stop(String eventId, String title, TransitPlace place, OffsetDateTime start, OffsetDateTime end,
                       OffsetDateTime availableFrom) {
    }

    private ChainPlanner() {
    }

    public static ChainResult plan(TransitPlace origin, String date, List<Stop> stops, int bufferMinutes,
                                   OffsetDateTime departAfter, RouteSearch search) {
        List<ChainLeg> legs = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        TransitPlace from = origin;
        OffsetDateTime previousEnd = departAfter;
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            OffsetDateTime earliest = stop.availableFrom() != null ? stop.availableFrom() : previousEnd;
            ChainLeg leg = legTo(i, from, stop, earliest, bufferMinutes, search);
            legs.add(leg);
            if (leg.warning() != null) {
                warnings.add(leg.warning());
            }
            from = stop.place();
            if (stop.end() != null) {
                previousEnd = stop.end();
            } else if (stop.start() != null) {
                previousEnd = stop.start();
            }
        }
        boolean allOnTime = legs.stream().allMatch(l -> l.status() == LegStatus.OK || l.status() == LegStatus.SAME_PLACE);
        return new ChainResult(origin, date, bufferMinutes, allOnTime, legs, warnings);
    }

    private static ChainLeg legTo(int index, TransitPlace from, Stop stop, OffsetDateTime earliest, int buffer,
                                  RouteSearch search) {
        String name = "„" + stop.title() + "”";
        if (stop.start() == null) {
            return leg(index, stop, LegStatus.UNKNOWN_TIME, null, List.of(), null, null,
                    name + ": organizator nie podał godziny – nie da się zaplanować dojazdu na czas.");
        }
        if (GeoDistance.km(from.lat(), from.lon(), stop.place().lat(), stop.place().lon()) < SAME_PLACE_KM) {
            return leg(index, stop, LegStatus.SAME_PLACE, null, List.of(), null, null, null);
        }
        OffsetDateTime target = stop.start().minusMinutes(buffer);
        if (earliest == null || !earliest.isAfter(target)) {
            OtpClient.Outcome arriveBy = search.plan(from, stop.place(), target, true, 3);
            List<TransitItinerary> fitting = arriveBy.itineraries().stream()
                    .filter(it -> it.arrival() != null && !it.arrival().isAfter(stop.start()))
                    .filter(it -> earliest == null || !it.departure().isBefore(earliest))
                    .sorted(Comparator.comparing(TransitItinerary::departure).reversed())
                    .toList();
            if (!fitting.isEmpty()) {
                TransitItinerary chosen = fitting.getFirst();
                return leg(index, stop, LegStatus.OK, new PlannedRoute(from, stop.place(), chosen),
                        fitting.subList(1, fitting.size()), slack(earliest, chosen), null, null);
            }
            if (earliest == null) {
                return leg(index, stop, LegStatus.NO_ROUTE, null, List.of(), null, null,
                        name + ": nie znaleziono połączenia komunikacją, które dowiezie na " + HOUR.format(stop.start())
                                + noRouteReason(arriveBy));
            }
        }
        // Nie da się przyjechać z buforem - najwcześniejszy odjazd po końcu poprzedniego punktu
        OtpClient.Outcome departAt = search.plan(from, stop.place(), earliest, false, 3);
        TransitItinerary first = departAt.itineraries().stream()
                .filter(it -> it.arrival() != null)
                .min(Comparator.comparing(TransitItinerary::arrival)).orElse(null);
        if (first == null) {
            return leg(index, stop, LegStatus.NO_ROUTE, null, List.of(), null, null,
                    name + ": nie znaleziono połączenia komunikacją" + noRouteReason(departAt));
        }
        PlannedRoute route = new PlannedRoute(from, stop.place(), first);
        if (!first.arrival().isAfter(stop.start())) {
            return leg(index, stop, LegStatus.OK, route, List.of(), slack(earliest, first), null,
                    name + ": zdążysz na styk – przyjazd " + HOUR.format(first.arrival()) + ", start "
                            + HOUR.format(stop.start()) + ".");
        }
        int late = (int) Math.ceil(Duration.between(stop.start(), first.arrival()).toSeconds() / 60.0);
        return leg(index, stop, LegStatus.LATE, route, List.of(), slack(earliest, first), late,
                name + ": nie zdążysz – najszybsze połączenie po " + HOUR.format(earliest) + " dociera o "
                        + HOUR.format(first.arrival()) + ", a wydarzenie zaczyna się o " + HOUR.format(stop.start())
                        + " (spóźnienie " + late + " min).");
    }

    private static Integer slack(OffsetDateTime earliest, TransitItinerary it) {
        return earliest == null ? null : (int) Duration.between(earliest, it.departure()).toMinutes();
    }

    private static String noRouteReason(OtpClient.Outcome outcome) {
        if (outcome.errorCodes().contains("OUTSIDE_SERVICE_PERIOD")) {
            return " (ten dzień jest poza zakresem rozkładu ZTM w planerze).";
        }
        if (outcome.errorCodes().contains("OUTSIDE_BOUNDS")) {
            return " (punkt poza obszarem planera).";
        }
        return ".";
    }

    private static ChainLeg leg(int index, Stop stop, LegStatus status, PlannedRoute route,
                                List<TransitItinerary> alternatives, Integer slack, Integer late, String warning) {
        return new ChainLeg(index, stop.eventId(), stop.title(), stop.start(), status, route, alternatives, slack, late,
                warning);
    }
}
