package pl.smartapp.backend.transit;

import pl.smartapp.backend.transit.TransitModels.ChainLeg;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.LegStatus;
import pl.smartapp.backend.transit.TransitModels.TransitItinerary;
import pl.smartapp.backend.transit.TransitModels.TransitLeg;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Teksty tras po polsku: opis punktu w planie dnia i zdania dla agenta głosowego. */
public final class TransitTexts {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private TransitTexts() {
    }

    /** Kolejne kroki: "17:24 pieszo 350 m (4 min) do: Jaśkowa Dolina 02 · 17:28 tramwaj 6 → Brama Wyżynna 02 (17 min) · …". */
    public static String steps(TransitItinerary it) {
        List<String> parts = new ArrayList<>();
        for (TransitLeg leg : it.legs()) {
            String at = leg.start() == null ? "" : HOUR.format(leg.start()) + " ";
            if (leg.walking()) {
                if (leg.durationMin() == 0 && leg.distanceM() < 30) {
                    continue;
                }
                parts.add(at + "pieszo " + leg.distanceM() + " m (" + leg.durationMin() + " min) do: " + leg.toName());
            } else {
                String line = OtpClient.modeName(leg.mode()) + (leg.line() == null ? "" : " " + leg.line());
                String direction = leg.headsign() == null ? "" : " (kier. " + leg.headsign() + ")";
                String delay = leg.delayMin() != null && leg.delayMin() > 0 ? ", opóźnienie " + leg.delayMin() + " min" : "";
                parts.add(at + line + direction + " z: " + leg.fromName() + " → " + leg.toName() + " (" + leg.durationMin()
                        + " min" + delay + ")");
            }
        }
        return String.join(" · ", parts);
    }

    /** Jedno zdanie do powiedzenia: kiedy wyjść, czym jechać, kiedy na miejscu. */
    public static String spoken(TransitItinerary it) {
        StringBuilder text = new StringBuilder("Wyjdź o ").append(HOUR.format(it.departure())).append(". ");
        List<String> rides = new ArrayList<>();
        for (TransitLeg leg : it.legs()) {
            if (!leg.walking()) {
                rides.add(OtpClient.modeName(leg.mode()) + (leg.line() == null ? "" : " " + leg.line())
                        + (leg.start() == null ? "" : " o " + HOUR.format(leg.start())) + " z przystanku " + leg.fromName()
                        + " do " + leg.toName());
            }
        }
        if (rides.isEmpty()) {
            text.append("Cała droga pieszo, ").append(it.walkDistanceM()).append(" m. ");
        } else {
            text.append(capitalize(String.join(", potem ", rides))).append(". ");
            if (it.transfers() > 0) {
                text.append("Przesiadki: ").append(it.transfers()).append(". ");
            }
            text.append("Pieszo łącznie ").append(it.walkMin()).append(" min. ");
        }
        text.append("Na miejscu o ").append(HOUR.format(it.arrival())).append('.');
        return text.toString();
    }

    /** Podsumowanie łańcucha dla agenta (kolejne dojazdy i ostrzeżenia). */
    public static String chainSummary(ChainResult chain) {
        List<String> lines = new ArrayList<>();
        for (ChainLeg leg : chain.legs()) {
            String name = "„" + leg.title() + "”";
            switch (leg.status()) {
                case OK -> lines.add("Na " + name + ": " + spoken(leg.route().itinerary()));
                case SAME_PLACE -> lines.add(name + " jest w tym samym miejscu – bez dojazdu.");
                case LATE, NO_ROUTE, UNKNOWN_TIME -> { /* w ostrzeżeniach */ }
            }
        }
        lines.addAll(chain.warnings().stream().filter(w -> !w.contains("na styk")).toList());
        lines.addAll(chain.warnings().stream().filter(w -> w.contains("na styk")).toList());
        if (chain.legs().stream().anyMatch(l -> l.status() == LegStatus.LATE)) {
            lines.add("Uwaga: nie na każde wydarzenie zdążysz – zaproponuj zmianę planu.");
        }
        return String.join(" ", lines);
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
