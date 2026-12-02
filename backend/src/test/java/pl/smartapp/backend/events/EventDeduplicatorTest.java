package pl.smartapp.backend.events;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test jednostkowy (bez Springa i bazy). Przypadki pochodzą z prawdziwych danych
 * data/events_gak.json + data/events_trojmiasto.json (zakres 2026-12-01..08) - tytuły i miejsca
 * są przepisane 1:1, bo cała trudność leży w tym, jak różnie źródła zapisują to samo.
 * Przypadki WBP (biblioteka) vs trojmiasto.pl - z data/events_wbp.json + events_trojmiasto.json.
 */
class EventDeduplicatorTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");

    private final EventDeduplicator deduplicator = new EventDeduplicator(ZONE, List.of("gak", "trojmiasto"));
    /** Kolejność jak w application.properties (app.events.source-priority). */
    private final EventDeduplicator withLibrary = new EventDeduplicator(ZONE, List.of("gak", "wbp", "trojmiasto"));

    // ---- duplikaty, które MAJĄ zostać znalezione ----

    @Test
    void sameEventFromInstitutionAndAggregatorKeepsInstitution() {
        // Tytuł zapisany inaczej (cudzysłowy, "|" vs przecinki, dopisek "Winda"), miejsce "GAK" vs "GAK.".
        Event trojmiasto = timed("trojmiasto-605144-2026-12-06-1100",
                "Spektakl \"Danka złodziejka świąt\", Teatr Barnaby, familijny, Winda", "2026-12-06T11:00:00+01:00",
                "GAK. Winda", "Gdańsk, Racławicka 17 (wejście od ul. Klonowicza)");
        Event gak = timed("gak-33642-2026-12-06",
                "„Danka złodziejka świąt” | Teatr Barnaby | spektakl familijny", "2026-12-06T11:00:00+01:00",
                "GAK Winda", "Wrzeszcz Dolny, Racławicka 17 (wejście od Klonowicza)");

        // trojmiasto ma więcej wypełnionych pól, ale priorytet źródła wygrywa.
        trojmiasto.setDescription("opis");
        trojmiasto.setBookingUrl("https://example.com/bilety");

        assertThat(deduplicator.findDuplicates(List.of(trojmiasto, gak)))
                .containsExactly(Map.entry("trojmiasto-605144-2026-12-06-1100", "gak-33642-2026-12-06"));
    }

    @Test
    void sameAnnouncementTwiceInOneSourceKeepsFullerRecord() {
        Event first = timed("trojmiasto-600338-2026-12-06", "epic impro: Kontynuacja. Grupa Rozszerzona",
                "2026-12-06T13:30:00+01:00", "Dom Rozwoju", "Gdańsk, Jana III Sobieskiego 62 (lok. 1)");
        Event second = timed("trojmiasto-600339-2026-12-06", "epic impro: Kontynuacja. Grupa Rozszerzona",
                "2026-12-06T13:30:00+01:00", "Dom Rozwoju", "Gdańsk, Jana III Sobieskiego 62 (lok. 1)");
        second.setDescription("opis");

        assertThat(deduplicator.findDuplicates(List.of(first, second)))
                .containsExactly(Map.entry("trojmiasto-600338-2026-12-06", "trojmiasto-600339-2026-12-06"));
    }

    @Test
    void tieIsBrokenBySmallerIdSoResultIsStable() {
        Event a = timed("trojmiasto-606722-2026-12-05", "Retro Party | DJ Funk Dee", "2026-12-05T22:00:00+01:00",
                "Miasto.", "Gdańsk, Chmielna 26");
        Event b = timed("trojmiasto-606725-2026-12-05", "Retro Party | DJ Funk Dee", "2026-12-05T22:00:00+01:00",
                "Miasto.", "Gdańsk, Chmielna 26");

        assertThat(deduplicator.findDuplicates(List.of(b, a)))
                .containsExactly(Map.entry("trojmiasto-606725-2026-12-05", "trojmiasto-606722-2026-12-05"));
    }

    @Test
    void venueMatchedByAddressWhenNamesDiffer() {
        // "Kino Żak" i "Klub ŻAK" to ten sam budynek - nazwy różne, adres się zgadza.
        Event kino = timed("trojmiasto-606243-2026-12-05", "Pikkuli i Świąteczny Renifer",
                "2026-12-05T11:00:00+01:00", "Kino Żak", "Gdańsk, al. Grunwaldzka 195/197");
        Event klub = timed("trojmiasto-606395-2026-12-05",
                "Seans przyjazny sensorycznie: Pikkuli i Świąteczny Renifer",
                "2026-12-05T11:00:00+01:00", "Klub ŻAK", "Gdańsk, al. Grunwaldzka 197");

        assertThat(deduplicator.sameEvent(kino, klub)).isTrue();
    }

    @Test
    void untimedExhibitionsWithSameDaysAreDuplicates() {
        // Wystawa trwająca miesiącami: start 00:00, koniec 23:59, timeKnown = false. Start w czasie letnim.
        Event a = untimed("trojmiasto-601886", "Zapisy. Leszek Brogowski i galeria gn 1978-1981",
                "2026-10-09T00:00:00+02:00", "2027-01-31T23:59:00+01:00",
                "Gdańska Galeria Fotografii", "Gdańsk, Stefana Jaracza 14 (budynek NOMUSU)");
        Event b = untimed("trojmiasto-602193", "Zapisy. Leszek Brogowski i galeria gn 1978-1981",
                "2026-10-09T00:00:00+02:00", "2027-01-31T23:59:00+01:00",
                "Gdańska Galeria Fotografii", "Gdańsk, Stefana Jaracza 14 (budynek NOMUSU)");

        assertThat(deduplicator.sameEvent(a, b)).isTrue();
    }

    @Test
    void groupOfThreePointsToOneMainEvent() {
        Event gak = timed("gak-33687-2026-12-05", "Slam w Blokowisku | Koniec!", "2026-12-05T19:00:00+01:00",
                "GAK Plama", "Pałubickiego 2, Gdańsk");
        Event t1 = timed("trojmiasto-605532-2026-12-05", "Slam w Blokowisku | Koniec!", "2026-12-05T19:00:00+01:00",
                "GAK. Plama", "Gdańsk, Pałubickiego 2");
        Event t2 = timed("trojmiasto-605533-2026-12-05", "Slam w Blokowisku - Koniec", "2026-12-05T19:00:00+01:00",
                "Plama", null);

        assertThat(deduplicator.findDuplicates(List.of(t1, t2, gak))).containsOnly(
                Map.entry("trojmiasto-605532-2026-12-05", "gak-33687-2026-12-05"),
                Map.entry("trojmiasto-605533-2026-12-05", "gak-33687-2026-12-05"));
    }

    @Test
    void unknownSourceRanksAfterKnownSources() {
        Event other = timed("nowe-1", "Slam w Blokowisku", "2026-12-05T19:00:00+01:00", "Plama", null);
        Event trojmiasto = timed("trojmiasto-1", "Slam w Blokowisku", "2026-12-05T19:00:00+01:00", "Plama", null);
        other.setDescription("opis"); // pełniejszy rekord nie przebija znanego źródła

        assertThat(deduplicator.findDuplicates(List.of(other, trojmiasto)))
                .containsExactly(Map.entry("nowe-1", "trojmiasto-1"));
    }

    @Test
    void libraryEventReprintedByAggregatorKeepsLibrary() {
        // trojmiasto.pl przedrukowuje spotkania z Biblioteki Oliwskiej: ten sam tytuł, adres zapisany inaczej.
        Event trojmiasto = timed("trojmiasto-606604-2026-12-08", "Spotkanie autorskie z Pauliną Hendel",
                "2026-12-08T18:00:00+01:00", "Biblioteka Oliwska", "Gdańsk, Opata Jacka Rybińskiego 9");
        Event wbp = timed("wbp-36619-2026-12-08", "Spotkanie autorskie z Pauliną Hendel",
                "2026-12-08T18:00:00+01:00", "Biblioteka Oliwska", "ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa");
        trojmiasto.setDescription("opis"); // pełniejszy przedruk nie przebija biblioteki (źródła pierwotnego)
        trojmiasto.setBookingUrl("https://example.com/bilety");

        assertThat(withLibrary.findDuplicates(List.of(trojmiasto, wbp)))
                .containsExactly(Map.entry("trojmiasto-606604-2026-12-08", "wbp-36619-2026-12-08"));
    }

    @Test
    void aggregatorShortTitleMatchesLibraryTitleWithAuthorName() {
        // trojmiasto.pl: "z autorem" zamiast nazwiska i ucięty cudzysłów; WBP: pełny tytuł z nazwiskiem.
        Event trojmiasto = timed("trojmiasto-606606-2026-12-04", "Spotkanie z autorem Delta. Przez Żuławy\"",
                "2026-12-04T18:00:00+01:00", "Biblioteka Oliwska", "Gdańsk, Opata Jacka Rybińskiego 9");
        Event wbp = timed("wbp-36581-2026-12-04",
                "Spotkanie z Tomaszem Słomczyńskim wokół reportażu „Delta. Przez Żuławy”",
                "2026-12-04T18:00:00+01:00", "Biblioteka Oliwska", "ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa");

        assertThat(withLibrary.findDuplicates(List.of(wbp, trojmiasto)))
                .containsExactly(Map.entry("trojmiasto-606606-2026-12-04", "wbp-36581-2026-12-04"));
    }

    @Test
    void authorMeetingFillerWordDoesNotHideDuplicate() {
        // "autorskie" jest tylko w przedruku - bez pominięcia tego słowa krótszy tytuł miał 3/4 słów (< 80%).
        Event trojmiasto = timed("trojmiasto-606763-2026-12-01", "Spotkanie autorskie z Moniką Milewską",
                "2026-12-01T18:00:00+01:00", "Biblioteka Oliwska", "Gdańsk, Opata Jacka Rybińskiego 9");
        Event wbp = timed("wbp-36568-2026-12-01",
                "Spotkanie z Moniką Milewską wokół książki „Boskie trele. Szkice o Oświeceniu i Rewolucji”.",
                "2026-12-01T18:00:00+01:00", "Biblioteka Oliwska", "ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa");

        assertThat(withLibrary.findDuplicates(List.of(trojmiasto, wbp)))
                .containsExactly(Map.entry("trojmiasto-606763-2026-12-01", "wbp-36568-2026-12-01"));
    }

    // ---- podobne, ale RÓŻNE wydarzenia - nie wolno ich skleić ----

    @Test
    void sameFilmInTwoCinemasIsNotDuplicate() {
        // Ten sam tytuł, te same dni, a nazwy zaczynają się tak samo ("Helios") - ale to dwa kina.
        Event forum = untimed("trojmiasto-606050", "Mój pies Barry - mikołajkowe seanse z konkursami HDD",
                "2026-12-05T00:00:00+01:00", "2026-12-06T23:59:00+01:00",
                "Helios Forum Gdańsk", "Gdańsk, Targ Sienny 7 (piętro 2)");
        Event metropolia = untimed("trojmiasto-606549", "Mój pies Barry - mikołajkowe seanse z konkursami HDD",
                "2026-12-05T00:00:00+01:00", "2026-12-06T23:59:00+01:00",
                "Helios Metropolia", "Gdańsk, Jana Kilińskiego 4");

        assertThat(deduplicator.findDuplicates(List.of(forum, metropolia))).isEmpty();
    }

    @Test
    void differentFilmsInSameCycleAreNotDuplicates() {
        // Wspólna końcówka tytułu ("mikołajkowe seanse z konkursami HDD") to tylko 4 z 6 słów.
        Event barry = untimed("trojmiasto-606549", "Mój pies Barry - mikołajkowe seanse z konkursami HDD",
                "2026-12-05T00:00:00+01:00", "2026-12-06T23:59:00+01:00",
                "Helios Metropolia", "Gdańsk, Jana Kilińskiego 4");
        Event chmurka = untimed("trojmiasto-606551", "Chmurka i Burza - mikołajkowe seanse z konkursami HDD",
                "2026-12-05T00:00:00+01:00", "2026-12-06T23:59:00+01:00",
                "Helios Metropolia", "Gdańsk, Jana Kilińskiego 4");

        assertThat(deduplicator.sameEvent(barry, chmurka)).isFalse();
    }

    @Test
    void twoShowsOnTheSameDayAreNotDuplicates() {
        Event morning = timed("trojmiasto-1-2026-12-06-1100", "Danka złodziejka świąt",
                "2026-12-06T11:00:00+01:00", "GAK Winda", null);
        Event afternoon = timed("trojmiasto-1-2026-12-06-1500", "Danka złodziejka świąt",
                "2026-12-06T15:00:00+01:00", "GAK Winda", null);

        assertThat(deduplicator.findDuplicates(List.of(morning, afternoon))).isEmpty();
    }

    @Test
    void knownAndUnknownTimeAreNotDuplicates() {
        // Nie wiemy, czy "5 grudnia, godzina nieznana" to ten sam seans co "5 grudnia 11:00".
        Event timed = timed("trojmiasto-1-2026-12-05", "Pikkuli i Świąteczny Renifer",
                "2026-12-05T11:00:00+01:00", "Winda", null);
        Event untimed = untimed("trojmiasto-2", "Pikkuli i Świąteczny Renifer",
                "2026-12-05T00:00:00+01:00", null, "Winda", null);

        assertThat(deduplicator.sameEvent(timed, untimed)).isFalse();
    }

    @Test
    void untimedEventsWithDifferentEndAreNotDuplicates() {
        Event shorter = untimed("trojmiasto-1", "Wystawa jubileuszowa", "2026-12-01T00:00:00+01:00",
                "2026-12-31T23:59:00+01:00", "Wielka Zbrojownia", null);
        Event longer = untimed("trojmiasto-2", "Wystawa jubileuszowa", "2026-12-01T00:00:00+01:00",
                "2027-01-31T23:59:00+01:00", "Wielka Zbrojownia", null);

        assertThat(deduplicator.sameEvent(shorter, longer)).isFalse();
    }

    @Test
    void differentGakVenuesAreNotSamePlace() {
        // Samo "GAK" w nazwie nie łączy placówek - to szum, liczy się "Winda" vs "Dom Sztuki".
        Event winda = timed("gak-1", "Danka złodziejka świąt", "2026-12-06T15:00:00+01:00", "GAK Winda", null);
        Event domSztuki = timed("trojmiasto-1", "Danka złodziejka świąt", "2026-12-06T15:00:00+01:00",
                "GAK Dom Sztuki", null);

        assertThat(deduplicator.sameEvent(winda, domSztuki)).isFalse();
    }

    @Test
    void singleWordTitleMustMatchExactly() {
        // "Koncert" zawiera się w "Koncert kolęd" w 100% - przy jednym słowie to za mało.
        Event a = timed("trojmiasto-1", "Koncert", "2026-12-06T18:00:00+01:00", "Filharmonia", null);
        Event b = timed("trojmiasto-2", "Koncert kolęd", "2026-12-06T18:00:00+01:00", "Filharmonia", null);
        Event c = timed("trojmiasto-3", "KONCERT!", "2026-12-06T18:00:00+01:00", "Filharmonia", null);

        assertThat(deduplicator.sameEvent(a, b)).isFalse();
        assertThat(deduplicator.sameEvent(a, c)).isTrue();
    }

    @Test
    void authorMeetingsWithDifferentAuthorsAreNotDuplicates() {
        // Po pominięciu "autorskie" zostaje imię i nazwisko - dwie autorki o tym samym imieniu to nadal 2/3 słów.
        Event hendel = timed("wbp-1", "Spotkanie autorskie z Pauliną Hendel", "2026-12-08T18:00:00+01:00",
                "Biblioteka Oliwska", null);
        Event prokop = timed("trojmiasto-1", "Spotkanie autorskie z Pauliną Prokop", "2026-12-08T18:00:00+01:00",
                "Biblioteka Oliwska", null);

        assertThat(withLibrary.findDuplicates(List.of(hendel, prokop))).isEmpty();
    }

    @Test
    void libraryScreeningsAreNotTheWholeFestival() {
        // WBP: pokazy EUROSHORTS w bibliotece 30.11-1.12; trojmiasto.pl: cały festiwal 30.11-6.12 "w Gdańsku".
        Event wbp = untimed("wbp-36897", "Festiwal Filmowy EUROSHORTS", "2026-11-30T00:00:00+01:00",
                "2026-12-01T23:59:00+01:00", "Biblioteka pod Żółwiem", "ul. Św. Ducha 111/113 80-834 Gdańsk Śródmieście");
        Event trojmiasto = untimed("trojmiasto-599326",
                "35. Międzynarodowy Festiwal Filmowy EUROSHORTS Młodzi Filmowcy 2026",
                "2026-11-30T00:00:00+01:00", "2026-12-06T23:59:00+01:00", "Gdańsk", "Gdańsk");

        assertThat(withLibrary.sameEvent(wbp, trojmiasto)).isFalse();
    }

    // ---- pomocnicze ----

    private static Event timed(String id, String title, String start, String venueName, String address) {
        return event(id, title, start, null, true, venueName, address);
    }

    private static Event untimed(String id, String title, String start, String end, String venueName,
                                 String address) {
        return event(id, title, start, end, false, venueName, address);
    }

    /** Encja z polami, których używa deduplikacja; reszta (opcjonalna) zostaje null. */
    private static Event event(String id, String title, String start, String end, boolean timeKnown,
                               String venueName, String address) {
        Event e = new Event(id);
        e.setSourceKey(EventMapper.sourceKeyOf(id));
        e.setTitle(title);
        e.setStart(OffsetDateTime.parse(start).toInstant());
        e.setEnd(end == null ? null : OffsetDateTime.parse(end).toInstant());
        e.setTimeKnown(timeKnown);
        e.setVenue(new Venue(venueName, address, null, null, null));
        return e;
    }
}
