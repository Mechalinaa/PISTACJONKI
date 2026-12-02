package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.planner.PlanItem.BreakItem;
import pl.smartapp.backend.planner.PlanItem.EventItem;
import pl.smartapp.backend.planner.PlanItem.PriceInfo;
import pl.smartapp.backend.planner.PlanItem.TravelItem;
import pl.smartapp.backend.planner.PlanItem.VenueInfo;
import pl.smartapp.backend.planner.PlanResponse.Alternative;
import pl.smartapp.backend.planner.PlanResponse.PlanB;
import pl.smartapp.backend.planner.PlanResponse.PlanStats;
import pl.smartapp.backend.planner.PlanResponse.RainVariant;
import pl.smartapp.backend.planner.PlanResponse.Replacement;
import pl.smartapp.backend.planner.TravelEstimator.Mode;
import pl.smartapp.backend.weather.RainRisk;
import pl.smartapp.backend.weather.WeatherInfo;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Plan jako zwykły tekst (sms / print) - czysta logika, bez Springa. */
class PlanTextFormatterTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private final PlanTextFormatter formatter = new PlanTextFormatter(WARSAW);

    private static OffsetDateTime at(String time) {
        return OffsetDateTime.parse("2026-12-01T" + time + ":00+01:00");
    }

    private static EventItem event(String id, String from, String to, boolean endEstimated, String title, String price) {
        return new EventItem(at(from), at(to), id, title, "spotkanie", endEstimated, false, at(from), endEstimated ? null : at(to),
                new VenueInfo("Biblioteka Oruńska", "ul. Gościnna 7, Gdańsk", "Orunia", 54.33, 18.62),
                new PriceInfo(price, null, null, price.equals("bezpłatne") ? true : null, null),
                true, null, "https://example.com/" + id, null, "bezpłatne; 1,2 km od startu (w linii prostej)",
                List.of("dostęp dla wózków: brak danych w źródle, warto zadzwonić do organizatora"), null);
    }

    private static TravelItem travel(String from, String to, Mode mode, int minutes) {
        return new TravelItem(at(from), at(to), null, "e1", mode, 2.8, minutes, true,
                "https://www.google.com/maps/dir/?api=1&origin=54.31,18.62&destination=54.33,18.62&travelmode=transit");
    }

    private static PlanResponse plan(List<PlanItem> items, PlanB planB, WeatherInfo weather) {
        PlanRequest request = PlanRequest.empty().withFrom(at("13:00")).withTo(at("19:00"));
        int events = (int) items.stream().filter(EventItem.class::isInstance).count();
        return new PlanResponse("Plan: " + events + " wydarzenia od 14:00 do 18:00.", items, planB, weather,
                new PlanStats(9, 3, events, Map.of(), false), request, List.of(), PlanResponse.NOTE, null);
    }

    private static final PlanB NO_PLAN_B = new PlanB(List.of(), null);

    @Test
    void smsHasDateTimesPlacePriceTravelAndOneLink() {
        PlanResponse plan = plan(List.of(
                travel("13:27", "13:45", Mode.TRANSIT, 18),
                event("e1", "14:00", "15:30", false, "Spacer po Oruni", "bezpłatne"),
                travel("15:30", "15:43", Mode.WALK, 13),
                event("e2", "16:00", "17:30", true, "Kawa i planszówki", "brak danych o cenie")), NO_PLAN_B, null);

        String sms = formatter.sms(plan);

        assertThat(sms).isEqualTo("""
                Gdańsk na dziś, wt 1.12:
                → dojazd ok. 18 min komunikacją (szacunek)
                14:00–15:30 Spacer po Oruni – Biblioteka Oruńska, ul. Gościnna 7, Gdańsk (bezpłatne)
                → dojście ok. 13 min pieszo (szacunek)
                16:00–ok. 17:30 Kawa i planszówki – Biblioteka Oruńska, ul. Gościnna 7, Gdańsk (cena: brak danych)
                Szczegóły: https://example.com/e1""");
        assertThat(sms).doesNotContain("**", "# ", "0 zł").containsOnlyOnce("https://");
    }

    @Test
    void smsAddsPlanBWhenItFits() {
        Alternative alt = new Alternative("a1", "Wystawa w Hevelianum", at("14:00"), at("15:15"), false, "Hevelianum",
                "20–30 zł", true, "https://example.com/a1", "pod dachem");
        PlanResponse plan = plan(List.of(event("e1", "14:00", "15:30", false, "Spacer po Oruni", "bezpłatne")),
                new PlanB(List.of(new Replacement("e1", List.of(alt))), null), null);

        assertThat(formatter.sms(plan)).contains("\nPlan B (zamiast 14:00): 14:00 Wystawa w Hevelianum – Hevelianum\nSzczegóły: https://example.com/e1");
    }

    @Test
    void samEventFromAnotherSourceIsNotPlanB() {
        Alternative duplicate = new Alternative("t1", "Spacer  po Oruni!", at("14:00"), at("15:30"), false, "Park",
                "bezpłatne", false, "https://example.com/t1", "bezpłatne");
        PlanResponse plan = plan(List.of(event("e1", "14:00", "15:30", false, "Spacer po Oruni", "bezpłatne")),
                new PlanB(List.of(new Replacement("e1", List.of(duplicate))), null), null);

        assertThat(formatter.sms(plan)).doesNotContain("Plan B");
        assertThat(formatter.print(plan, Map.of())).doesNotContain("PLAN B", "https://example.com/t1");
    }

    @Test
    void placeDoesNotRepeatVenueNameFromAddress() {
        assertThat(PlanTextFormatter.place(new VenueInfo("GAK Scena Muzyczna", "GAK. Scena Muzyczna, ul. Nowiny 2b", null, null, null)))
                .isEqualTo("GAK. Scena Muzyczna, ul. Nowiny 2b");
        assertThat(PlanTextFormatter.place(new VenueInfo("Hevelianum", null, null, null, null))).isEqualTo("Hevelianum");
        assertThat(PlanTextFormatter.place(null)).isNull();
    }

    @Test
    void smsRainVariantSaysWhenIndoorIsNotConfirmed() {
        EventItem indoor = event("r1", "16:00", "17:00", false, "Planszówki w bibliotece", "bezpłatne");
        PlanResponse plan = plan(List.of(event("e1", "14:00", "15:30", false, "Spacer po Oruni", "bezpłatne")),
                new PlanB(List.of(), new RainVariant("Prognoza: deszcz.", false, List.of(indoor))), null);

        assertThat(formatter.sms(plan)).contains("Plan B na deszcz: 16:00 Planszówki w bibliotece (brak danych, czy pod dachem)");
    }

    @Test
    void longSmsIsTruncatedHonestly() {
        List<PlanItem> items = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String from = String.format("%02d:00", 10 + 2 * i);
            String to = String.format("%02d:30", 11 + 2 * i);
            items.add(event("e" + i, from, to, false,
                    "Bardzo długi tytuł wydarzenia numer " + i + " który ciągnie się i ciągnie bez końca aż do skutku", "30 zł"));
        }
        String sms = formatter.sms(plan(items, NO_PLAN_B, null));

        assertThat(sms.length()).isLessThanOrEqualTo(PlanTextFormatter.SMS_LIMIT);
        assertThat(sms).contains("pełny plan w aplikacji").contains("…").contains("Szczegóły: https://example.com/e0");
        long shown = sms.lines().filter(l -> l.matches("^\\d\\d:\\d\\d–.*")).count();
        int hidden = 5 - (int) shown;
        assertThat(hidden).isPositive();
        assertThat(sms).contains("+ " + hidden + " " + PlanTextFormatter.points(hidden) + ", pełny plan w aplikacji");
    }

    @Test
    void emptyPlanSmsIsTheMessage() {
        PlanResponse empty = new PlanResponse("Nie udało się ułożyć planu. Wydłuż okno (from/to).", List.of(), NO_PLAN_B, null,
                new PlanStats(0, 0, 0, Map.of(), false), PlanRequest.empty().withFrom(at("13:00")).withTo(at("19:00")),
                List.of(), PlanResponse.NOTE, null);

        assertThat(formatter.sms(empty)).isEqualTo("Gdańsk na dziś, wt 1.12:\nNie udało się ułożyć planu. Wydłuż okno (from/to).");
        assertThat(formatter.print(empty, Map.of())).contains("Wtorek, 1 grudnia 2026, 13:00–19:00", "Pogoda: brak prognozy")
                .doesNotContain("PLAN B");
    }

    @Test
    void timesAreShownInWarsawEvenForUtcOffsets() {
        EventItem utc = new EventItem(OffsetDateTime.parse("2026-12-01T13:00:00Z"), OffsetDateTime.parse("2026-12-01T14:00:00Z"),
                "e1", "Koncert", "muzyka", false, false, null, null, null, new PriceInfo("30 zł", BigDecimal.TEN, null, false, null),
                null, null, "https://example.com/e1", null, null, List.of(), null);
        String sms = formatter.sms(plan(List.of(utc), NO_PLAN_B, null));

        assertThat(sms).contains("14:00–15:00 Koncert (30 zł)");
    }

    @Test
    void printHasAddressesLinksAccessibilityTravelRoutePlanBAndWeather() {
        Alternative alt = new Alternative("a1", "Wystawa w Hevelianum", at("14:00"), at("15:15"), false, "Hevelianum",
                "20–30 zł", true, "https://example.com/a1", "pod dachem");
        PlanResponse plan = plan(List.of(
                        travel("13:27", "13:45", Mode.TRANSIT, 18),
                        event("e1", "14:00", "15:30", false, "Spacer po Oruni", "bezpłatne"),
                        new BreakItem(at("15:30"), at("16:45"), 75, "Czas wolny."),
                        event("e2", "17:00", "18:30", true, "Kawa i planszówki", "brak danych o cenie")),
                new PlanB(List.of(new Replacement("e1", List.of(alt))), null),
                new WeatherInfo("Prognoza Open-Meteo na 13:00–19:00: szansa opadów do 60%.", RainRisk.MEDIUM,
                        "https://api.open-meteo.com/v1/forecast"));
        Map<String, AccessibilityDto> access = new HashMap<>();
        access.put("e1", new AccessibilityDto(true, null, null, null, false, null, null));
        access.put("e2", new AccessibilityDto(null, null, null, null, null, null, null));

        String print = formatter.print(plan, access);

        assertThat(print).contains(
                "GDAŃSK NA DZIŚ – PLAN DNIA\nWtorek, 1 grudnia 2026, 13:00–19:00",
                "Pogoda: Prognoza Open-Meteo na 13:00–19:00: szansa opadów do 60%.",
                "   Dojazd: ok. 18 min komunikacją, ok. 2,8 km (szacunek)\n   Trasa: https://www.google.com/maps/dir/",
                "1. 14:00–15:30  Spacer po Oruni\n   Miejsce: Biblioteka Oruńska, ul. Gościnna 7, Gdańsk\n   Cena: bezpłatne",
                "   Dostępność (wg źródła): dostęp dla wózków: tak; bez schodów: nie; pozostałe: brak danych",
                "   Źródło: https://example.com/e1",
                "   Przerwa 15:30–16:45 (75 min): Czas wolny.",
                "2. 17:00–ok. 18:30  Kawa i planszówki\n   (źródło nie podaje godziny zakończenia – koniec to szacunek)",
                "   Cena: cena: brak danych",
                "   Dostępność (wg źródła): brak danych o dostępności",
                "PLAN B\nZamiast: 14:00 Spacer po Oruni\n - 14:00–15:15  Wystawa w Hevelianum – Hevelianum (20–30 zł)\n   Źródło: https://example.com/a1",
                "Uwaga: " + PlanResponse.NOTE);
        assertThat(print).doesNotContain("0 zł\n", "**");
    }

    @Test
    void accessibilityShowsOnlyWhatTheSourceSays() {
        assertThat(PlanTextFormatter.accessibility(null)).isEqualTo("brak danych o dostępności");
        assertThat(PlanTextFormatter.accessibility(new AccessibilityDto(null, null, null, null, null, null, " Podjazd od ul. Kolejowej ")))
                .isEqualTo("opis ze źródła: „Podjazd od ul. Kolejowej”");
        assertThat(PlanTextFormatter.accessibility(new AccessibilityDto(null, null, true, null, null, null, null)))
                .isEqualTo("toaleta dostępna: tak; pozostałe: brak danych");
    }

    @Test
    void polishPluralOfPoints() {
        assertThat(PlanTextFormatter.points(1)).isEqualTo("punkt");
        assertThat(PlanTextFormatter.points(3)).isEqualTo("punkty");
        assertThat(PlanTextFormatter.points(5)).isEqualTo("punktów");
        assertThat(PlanTextFormatter.points(12)).isEqualTo("punktów");
        assertThat(PlanTextFormatter.points(22)).isEqualTo("punkty");
    }
}
