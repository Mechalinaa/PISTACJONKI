package pl.smartapp.backend.transit;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Model tras komunikacji miejskiej (odpowiedzi /api/transit/** i trasa zapisywana w planie dnia).
 * Godziny to OffsetDateTime w strefie Europe/Warsaw. Geometria odcinka = encoded polyline (format Google, precyzja 5).
 */
public final class TransitModels {

    private TransitModels() {
    }

    /** Punkt trasy: etykieta do pokazania/powiedzenia i współrzędne. */
    public record TransitPlace(String label, double lat, double lon) {
    }

    /**
     * Odcinek trasy.
     *
     * @param mode     WALK, BUS, TRAM, RAIL, FERRY…
     * @param line     numer linii (null dla odcinków pieszych)
     * @param delayMin opóźnienie z GTFS-RT w minutach (null = brak danych na żywo)
     */
    public record TransitLeg(
            String mode,
            String line,
            String headsign,
            String fromName,
            String toName,
            double fromLat,
            double fromLon,
            double toLat,
            double toLon,
            OffsetDateTime start,
            OffsetDateTime end,
            int durationMin,
            int distanceM,
            boolean realTime,
            Integer delayMin,
            String geometry
    ) {
        public boolean walking() {
            return "WALK".equals(mode);
        }
    }

    /** Jeden wariant przejazdu. walkMin / walkDistanceM = suma odcinków pieszych. */
    public record TransitItinerary(
            OffsetDateTime departure,
            OffsetDateTime arrival,
            int durationMin,
            int walkMin,
            int walkDistanceM,
            int transfers,
            String summary,
            List<TransitLeg> legs
    ) {
    }

    /** Trasa A → B z wariantami. arriveBy = time to najpóźniejszy przyjazd (inaczej najwcześniejszy odjazd). */
    public record RouteResult(
            TransitPlace from,
            TransitPlace to,
            OffsetDateTime time,
            boolean arriveBy,
            List<TransitItinerary> itineraries
    ) {
    }

    /** Trasa wybrana do planu dnia (JSON w day_plan_items.route i w planie gościa). */
    public record PlannedRoute(TransitPlace from, TransitPlace to, TransitItinerary itinerary) {
    }

    public enum LegStatus {
        /** zdążysz (z zapasem bufferMinutes przed startem) */
        OK,
        /** najszybsze połączenie po końcu poprzedniego punktu dociera za późno */
        LATE,
        /** OTP nie znalazł żadnego połączenia */
        NO_ROUTE,
        /** to samo miejsce co poprzedni punkt – bez dojazdu */
        SAME_PLACE,
        /** wydarzenie bez znanej godziny – nie da się zaplanować dojazdu na czas */
        UNKNOWN_TIME
    }

    /**
     * Dojazd do jednego punktu łańcucha.
     *
     * @param route        wybrany wariant (null przy NO_ROUTE / SAME_PLACE / UNKNOWN_TIME)
     * @param alternatives inne warianty, które też zdążają (do wyboru w UI)
     * @param slackMin     zapas między końcem poprzedniego punktu a odjazdem (null dla dojazdu ze startu)
     * @param lateMin      spóźnienie względem startu wydarzenia (tylko LATE)
     */
    public record ChainLeg(
            int index,
            String eventId,
            String title,
            OffsetDateTime eventStart,
            LegStatus status,
            PlannedRoute route,
            List<TransitItinerary> alternatives,
            Integer slackMin,
            Integer lateMin,
            String warning
    ) {
    }

    /** Wynik planowania łańcuchowego. allOnTime = każdy dojazd OK albo SAME_PLACE. */
    public record ChainResult(
            TransitPlace origin,
            String date,
            int bufferMinutes,
            boolean allOnTime,
            List<ChainLeg> legs,
            List<String> warnings
    ) {
    }

    /** Stan OTP: dostępność i zakres dat rozkładu (GTFS) w załadowanym grafie. */
    public record TransitStatus(boolean available, OffsetDateTime serviceStart, OffsetDateTime serviceEnd, String message) {
    }
}
