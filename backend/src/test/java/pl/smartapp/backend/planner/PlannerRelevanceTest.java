package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.planner.EventScorer.Candidate;
import pl.smartapp.backend.planner.EventScorer.IndoorMode;
import pl.smartapp.backend.planner.PlannerFixtures.Ev;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.smartapp.backend.planner.PlannerFixtures.ev;
import static pl.smartapp.backend.planner.PlannerFixtures.params;
import static pl.smartapp.backend.planner.PlannerFixtures.window;

/**
 * Trafność dla konkretnych osób: kiedy wydarzenie jest "dla dzieci", a kiedy tylko "można z dziećmi",
 * wydarzenia dla osób g/Głuchych, plan seniorki, preferencja języka i duplikaty. Czysta logika, dane z PlannerFixtures.
 */
class PlannerRelevanceTest {

    private static AudienceDto groups(Integer ageMin, String... groups) {
        return new AudienceDto(ageMin, null, null, List.of(groups));
    }

    private static Candidate score(PlanRequest request, Ev event) {
        return (Candidate) new EventScorer(params(request), IndoorMode.ANY, false).evaluate(event.build());
    }

    private static PlanRequest adult() {
        return window("10:00", "20:00");
    }

    private static PlanRequest family() {
        return window("10:00", "20:00").withNeeds(List.of("family"));
    }

    // ---------------------------------------------------------------- 2a: "dla dzieci" a "można z dziećmi"

    @Test
    void broadChildrenLabelWithoutAnyOtherTraceIsOnlySuitableForChildren() {
        // Trojmiasto.pl: ikona "dla dzieci" przy wystawie muzealnej - grupa [dzieci] bez tagów, wieku i kategorii dla dzieci.
        EventDto exhibition = ev("baltyk", "11:00", "12:00").category("wystawa").sourceCategory("wystawy, spotkania")
                .audience(groups(null, "dzieci")).build();
        assertThat(EventScorer.childrenOnly(exhibition)).isFalse();

        Candidate forAdult = score(adult(), ev("baltyk", "11:00", "12:00").category("wystawa")
                .sourceCategory("wystawy, spotkania").audience(groups(null, "dzieci")));
        Candidate plain = score(adult(), ev("plain", "11:00", "12:00").category("wystawa"));
        assertThat(forAdult.score()).isEqualTo(plain.score()); // bez kary w planie dorosłej osoby
        assertThat(forAdult.warnings()).doesNotContain(EventScorer.WARN_CHILDREN_ONLY);

        // W planie rodziny dalej premia "dla dzieci/rodzin (wg źródła)", jak dotąd.
        Candidate forFamily = score(family(), ev("baltyk", "11:00", "12:00").category("wystawa")
                .audience(groups(null, "dzieci")));
        assertThat(forFamily.why()).contains("dla dzieci/rodzin (wg źródła)");
    }

    @Test
    void childrenOnlyNeedsAnExplicitTraceThatTheEventIsForYoungPeople() {
        // fraza "dla dzieci" w tytule/opisie (ślad scrapera)
        assertThat(EventScorer.childrenOnly(ev("t", "11:00", null).audience(groups(null, "dzieci"))
                .tags("audience:dzieci:text").build())).isTrue();
        // zakres wieku kończący się przed dorosłością
        assertThat(EventScorer.childrenOnly(ev("w", "11:00", null).audience(groups(5, "dzieci"))
                .tags("wiek:5-12").build())).isTrue();
        assertThat(EventScorer.childrenOnly(ev("w2", "11:00", null).audience(groups(null, "dzieci"))
                .tags("wiek:7-9").build())).isTrue();
        // minimalny wiek podany przez źródło przy grupie tylko dla młodych ("Wiek: 4+")
        assertThat(EventScorer.childrenOnly(ev("a", "11:00", null).audience(groups(4, "dzieci")).build())).isTrue();
        // kategoria źródła wprost dla dzieci (WBP)
        assertThat(EventScorer.childrenOnly(ev("c", "11:00", null).audience(groups(null, "dzieci"))
                .sourceCategory("Wydarzenia dla dzieci").build())).isTrue();
        assertThat(EventScorer.childrenOnly(ev("c2", "11:00", null).audience(groups(null, "dzieci"))
                .sourceCategory("Wydarzenia dla młodzieży").build())).isTrue();
        // młodzież / rodziny - szeroka ikona ich nie daje; "rodziny" bez dorosłych = wydarzenie familijne
        assertThat(EventScorer.childrenOnly(ev("m", "11:00", null).audience(groups(12, "mlodziez")).build())).isTrue();
        assertThat(EventScorer.childrenOnly(ev("r", "11:00", null).audience(groups(null, "rodziny")).build())).isTrue();
        assertThat(EventScorer.childrenOnly(ev("dr", "11:00", null).audience(groups(null, "dzieci", "rodziny")).build())).isTrue();
    }

    @Test
    void eventsAlsoForAdultsOrWithOpenAgeRangeAreNeverChildrenOnly() {
        assertThat(EventScorer.childrenOnly(ev("d", "11:00", null).audience(groups(null, "dzieci", "dorosli"))
                .tags("audience:dzieci:text").build())).isFalse();
        assertThat(EventScorer.childrenOnly(ev("s", "11:00", null).audience(groups(null, "rodziny", "seniorzy")).build())).isFalse();
        // "osoby w wieku 8-99 lat" - zakres nie kończy się przed dorosłością, a bez ageMin to za mało
        assertThat(EventScorer.childrenOnly(ev("hp", "11:00", null).audience(groups(null, "dzieci"))
                .tags("wiek:8-99").build())).isFalse();
        // inna grupa "dla dorosłych" w kategorii źródła nie robi z wydarzenia dziecięcego
        assertThat(EventScorer.childrenOnly(ev("wbp", "11:00", null).audience(groups(null, "dzieci"))
                .sourceCategory("Wydarzenia dla dorosłych").build())).isFalse();
        assertThat(EventScorer.childrenOnly(ev("none", "11:00", null).build())).isFalse();
    }

    @Test
    void childrenOnlyIsPenalisedForAdultButNotForFamilyOrYoungAudience() {
        Ev kids = ev("kids", "11:00", "12:00").audience(groups(null, "dzieci")).tags("audience:dzieci:text");
        Candidate adult = score(adult(), kids);
        Candidate plain = score(adult(), ev("kids", "11:00", "12:00"));
        assertThat(adult.score()).isEqualTo(plain.score() + EventScorer.CHILDREN_ONLY);
        assertThat(adult.warnings()).contains(EventScorer.WARN_CHILDREN_ONLY);

        assertThat(score(family(), kids).warnings()).doesNotContain(EventScorer.WARN_CHILDREN_ONLY);
        assertThat(score(window("10:00", "20:00").withNeeds(List.of("stroller")), kids).warnings())
                .doesNotContain(EventScorer.WARN_CHILDREN_ONLY);
        PlanRequest youth = window("10:00", "20:00");
        youth = new PlanRequest(youth.start(), youth.from(), youth.to(), null, null, null, null, null, null, "mlodziez", null, null);
        assertThat(score(youth, kids).warnings()).doesNotContain(EventScorer.WARN_CHILDREN_ONLY);
    }

    // ---------------------------------------------------------------- 2b: polski język migowy

    @Test
    void deafOnlyEventIsPenalisedForPersonWithoutSignLanguageNeed() {
        Ev pjm = ev("pjm", "13:00", "14:00").category("wystawa").audience(groups(null, "gluchi")).signLanguage(true);
        Candidate hearing = score(adult(), pjm);
        Candidate plain = score(adult(), ev("pjm", "13:00", "14:00").category("wystawa").signLanguage(true));
        assertThat(hearing.score()).isEqualTo(plain.score() + EventScorer.DEAF_ONLY);
        assertThat(hearing.warnings()).contains(EventScorer.WARN_DEAF_ONLY);
    }

    @Test
    void deafOnlyEventIsNotPenalisedWithSignLanguageInductionLoopOrDeafAudience() {
        Ev pjm = ev("pjm", "13:00", "14:00").audience(groups(null, "gluchi"));
        for (PlanRequest request : List.of(
                window("10:00", "20:00").withNeeds(List.of("signLanguage")),
                window("10:00", "20:00").withNeeds(List.of("pjm")),
                window("10:00", "20:00").withNeeds(List.of("inductionLoop")))) {
            assertThat(score(request, pjm).warnings()).as(request.needs().toString()).doesNotContain(EventScorer.WARN_DEAF_ONLY);
        }
        PlanRequest deaf = window("10:00", "20:00");
        deaf = new PlanRequest(deaf.start(), deaf.from(), deaf.to(), null, null, null, null, null, null, "gluchi", null, null);
        assertThat(score(deaf, pjm).warnings()).doesNotContain(EventScorer.WARN_DEAF_ONLY);
    }

    @Test
    void eventAccessibleInSignLanguageForEveryoneIsNotDeafOnly() {
        // "tłumaczenie na PJM" przy spektaklu dla dorosłych - wydarzenie dostępne, nie skierowane wyłącznie do g/Głuchych.
        assertThat(EventScorer.deafOnly(ev("t", "19:00", null).audience(groups(null, "dorosli", "gluchi")).build())).isFalse();
        assertThat(EventScorer.deafOnly(ev("t2", "19:00", null).signLanguage(true).build())).isFalse();
        assertThat(EventScorer.deafOnly(ev("t3", "19:00", null).audience(groups(null, "gluchi")).build())).isTrue();
    }

    @Test
    void signLanguageNeedUsesAccessibilityFieldAndDeafGroup() {
        PlanRequest pjm = window("10:00", "20:00").withNeeds(List.of("signLanguage"));
        assertThat(score(pjm, ev("yes", "11:00", "12:00").signLanguage(true)).why()).contains("tłumaczenie PJM: tak (wg źródła)");
        assertThat(score(pjm, ev("group", "11:00", "12:00").audience(groups(null, "gluchi"))).why())
                .contains("tłumaczenie PJM: tak (wg źródła)");
        assertThat(score(pjm, ev("unknown", "11:00", "12:00")).warnings())
                .contains("tłumaczenie PJM: brak danych w źródle, warto zadzwonić do organizatora");
        // "Nie zapewniamy tłumaczenia na PJM" (signLanguage: false) - źródło mówi wprost, że się nie da
        assertThat(new EventScorer(params(pjm), IndoorMode.ANY, false).evaluate(ev("no", "11:00", "12:00").signLanguage(false).build()))
                .isInstanceOf(EventScorer.Rejected.class);
        assertThat(Need.parse("PJM")).contains(Need.SIGN_LANGUAGE);
        assertThat(Need.parse("język migowy")).contains(Need.SIGN_LANGUAGE);
    }

    // ---------------------------------------------------------------- 2c: seniorzy i wolne tempo

    private static PlanRequest senior(String from, String to) {
        PlanRequest r = window(from, to).withNeeds(List.of("slowWalk"));
        return new PlanRequest(r.start(), r.from(), r.to(), null, null, r.needs(), null, null, null, "seniorzy", null, null);
    }

    @Test
    void seniorGroupClearlyBeatsEventForEveryone() {
        Candidate forSeniors = score(senior("10:00", "20:00"), ev("s", "12:00", "13:00").audience(groups(60, "seniorzy")));
        Candidate general = score(senior("10:00", "20:00"), ev("g", "12:00", "13:00"));
        assertThat(forSeniors.score()).isEqualTo(general.score() + EventScorer.AUDIENCE_MATCH);
        assertThat(forSeniors.why()).contains("dla: seniorzy");
        assertThat(forSeniors.warnings()).noneMatch(w -> w.contains("seniorów"));
    }

    @Test
    void adultOnlyLateAndClubEventsArePenalisedInSeniorPlan() {
        PlanRequest krystyna = senior("10:00", "23:59");
        double plain = score(krystyna, ev("plain", "17:00", "18:00")).score();

        Candidate eighteen = score(krystyna, ev("18", "17:00", "18:00").audience(groups(18, "dorosli")));
        assertThat(eighteen.score()).isEqualTo(plain + EventScorer.SENIOR_MISMATCH);
        assertThat(eighteen.warnings()).contains("wg źródła od 18 lat – mniej pasuje do planu dla seniorów");

        Candidate late = score(krystyna, ev("late", "21:00", "23:00"));
        assertThat(late.warnings()).contains(EventScorer.WARN_SENIOR_LATE);
        Candidate lateEnd = score(krystyna, ev("lateEnd", "20:00", null).category("muzyka")); // ok. 22:00 - jeszcze nie
        assertThat(lateEnd.warnings()).doesNotContain(EventScorer.WARN_SENIOR_LATE);
        Candidate pastMidnight = score(krystyna, ev("night", "20:30", "23:30")); // koniec po 23:00
        assertThat(pastMidnight.warnings()).contains(EventScorer.WARN_SENIOR_LATE);

        Candidate club = score(krystyna, ev("dj", "19:00", "21:00").category("taniec"));
        assertThat(club.warnings()).contains(EventScorer.WARN_SENIOR_CLUB);
        assertThat(club.score()).isEqualTo(plain + EventScorer.SENIOR_MISMATCH); // jedna kara, nawet przy dwóch powodach
        assertThat(score(krystyna, ev("dance", "11:00", "12:30").category("taniec")).warnings())
                .doesNotContain(EventScorer.WARN_SENIOR_CLUB); // przedpołudniowe zajęcia taneczne pasują
    }

    @Test
    void seniorRulesApplyOnlyToSeniorPlanAndNeverToSeniorEvents() {
        Ev party = ev("party", "21:00", "23:30").category("taniec").audience(groups(18, "dorosli"));
        assertThat(score(adult().withTo(PlannerFixtures.at("23:59")), party).warnings()).noneMatch(w -> w.contains("seniorów"));
        // grupa seniorzy wygrywa z wiekiem i godziną (np. "Darmowy bilet dla seniorów", ageMin 60)
        assertThat(EventScorer.seniorMismatch(ev("60", "21:00", null).audience(groups(60, "seniorzy")).build(),
                PlannerFixtures.at("21:00").atZoneSameInstant(PlannerFixtures.WARSAW),
                PlannerFixtures.at("22:00").atZoneSameInstant(PlannerFixtures.WARSAW), false)).isEmpty();
    }

    @Test
    void slowWalkPlanPrefersCloserEventsAndFewerTransitLegs() {
        // Dwa podobne wydarzenia: blisko (pieszo) i daleko (komunikacją). Przy szybkim tempie oba się mieszczą i mają
        // prawie tyle samo punktów; przy lasce dojazd i przesiadka kosztują więcej.
        PlanParams slow = params(window("10:00", "20:00").withNeeds(List.of("slowWalk")));
        PlanParams fast = params(window("10:00", "20:00"));
        TravelEstimator.Travel transit = TravelEstimator.estimate(PlannerFixtures.START.lat(), PlannerFixtures.START.lng(),
                PlannerFixtures.FAR[0], PlannerFixtures.FAR[1], true);
        assertThat(transit.mode()).isEqualTo(TravelEstimator.Mode.TRANSIT);
        assertThat(DayPlanner.travelCost(transit, slow)).isEqualTo(
                DayPlanner.TRAVEL_PENALTY_PER_MIN_SLOW * transit.minutes() + DayPlanner.TRANSIT_LEG_SLOW);
        assertThat(DayPlanner.travelCost(transit, slow)).isGreaterThan(DayPlanner.travelCost(transit, fast) + 2);

        DayPlan plan = new DayPlanner().plan(PlannerFixtures.build(
                ev("near", "12:00", "13:00").at(PlannerFixtures.NEAR),
                ev("far", "12:00", "13:00").at(PlannerFixtures.FAR)), slow, null);
        assertThat(plan.scheduled()).extracting(DayPlan.ScheduledEvent::eventId).containsExactly("near");
    }

    // ---------------------------------------------------------------- 2d: wybór planu

    private static List<String> planIds(PlanRequest request, Ev... events) {
        return new DayPlanner().plan(PlannerFixtures.build(events), params(request), null).scheduled().stream()
                .map(DayPlan.ScheduledEvent::eventId).toList();
    }

    private static PlanRequest withLang(PlanRequest r, String... lang) {
        return new PlanRequest(r.start(), r.from(), r.to(), r.budget(), r.interests(), r.needs(), r.maxDistanceKm(),
                r.excludeEventIds(), List.of(lang), r.audience(), r.indoorOnly(), r.maxEvents());
    }

    /** Jak u Oleny w czwartek: jedno wydarzenie w jej języku blokuje dwa sloty, w których mieszczą się dwa przeciętne. */
    private static Ev[] olenaThursday() {
        return new Ev[]{
                ev("warsztaty", "17:00", "18:30").category("warsztaty"),
                ev("film", "19:00", "21:00").category("film"),
                ev("letstalk", "17:30", "19:00").category("nauka").languages("en")};
    }

    @Test
    void eventInPreferredLanguageIsInPlanWhenItFits() {
        PlanRequest olena = withLang(window("15:00", "21:00").withInterests(List.of("spotkanie", "warsztaty")), "uk", "en");
        assertThat(planIds(olena, olenaThursday())).contains("letstalk");
        // Bez lang wygrywa suma dwóch wydarzeń - zmiana dotyczy tylko wyraźnej preferencji.
        assertThat(planIds(window("15:00", "21:00").withInterests(List.of("spotkanie", "warsztaty")), olenaThursday()))
                .containsExactly("warsztaty", "film");
    }

    @Test
    void eventForRequestedAudienceIsInPlanWhenItFits() {
        PlanRequest krystyna = senior("15:00", "21:00");
        List<String> ids = planIds(krystyna,
                ev("a", "17:00", "18:30"), ev("b", "19:00", "20:30"),
                ev("seniors", "17:30", "19:00").audience(groups(null, "seniorzy")).at(PlannerFixtures.FAR));
        assertThat(ids).contains("seniors");
    }

    @Test
    void matchedFlagFollowsWhatThePersonAskedFor() {
        PlanRequest music = window("10:00", "20:00").withInterests(List.of("muzyka"));
        assertThat(score(music, ev("m", "12:00", "13:00").category("muzyka")).matched()).isTrue();
        assertThat(score(music, ev("x", "12:00", "13:00").category("sport")).matched()).isFalse();
        assertThat(score(adult(), ev("x", "12:00", "13:00").category("sport")).matched()).isTrue(); // o nic nie prosił
        // kategoria pasuje, ale wydarzenie dla dzieci w planie dorosłego - nie jest trafione
        Candidate kidsFilm = score(music, ev("k", "12:00", "13:00").category("muzyka").audience(groups(4, "dzieci")));
        assertThat(kidsFilm.matched()).isFalse();
        assertThat(kidsFilm.mismatch()).isTrue();
        assertThat(DayPlanner.EVENT_BONUS_UNMATCHED).isLessThan(DayPlanner.EVENT_BONUS);
    }

    @Test
    void eventForAnotherGroupIsUsedOnlyWhenNothingElseFits() {
        Ev kids = ev("kids", "12:00", "13:00").audience(groups(null, "dzieci")).tags("audience:dzieci:text");
        Ev pjm = ev("pjm", "15:00", "16:00").audience(groups(null, "gluchi"));
        assertThat(planIds(adult(), kids, pjm, ev("plain", "17:00", "18:00"))).containsExactly("plain");
        assertThat(planIds(adult(), kids, pjm)).isNotEmpty(); // lepszy plan z karą i ostrzeżeniem niż pusty
        Ev adultsOnly = ev("adults", "12:00", "13:00").audience(groups(null, "dorosli"));
        assertThat(planIds(family(), adultsOnly, ev("plain", "15:00", "16:00"))).containsExactly("plain");
    }

    // ---------------------------------------------------------------- 2e: duplikaty w planie i planie B

    private static List<PlanResponse.Alternative> alternatives(DayPlan plan) {
        return plan.planB().replacements().stream().flatMap(r -> r.alternatives().stream()).toList();
    }

    @Test
    void replacementIsNeverTheSameEventFromAnotherSourceOrAnotherOccurrenceOfTheSeries() {
        DayPlan plan = new DayPlanner().plan(PlannerFixtures.build(
                ev("gak-1", "12:00", "13:00").title("Danka złodziejka świąt – spektakl familijny"),
                // ten sam spektakl z agregatora: inne id, inna nazwa miejsca (baza go nie skleiła)
                ev("trojmiasto-9", "12:00", "13:00").title("Spektakl Danka złodziejka świąt").at(PlannerFixtures.FAR),
                // inne wystąpienie tej samej serii tego dnia
                ev("s-1", "15:00", "16:00").title("Warsztaty ceramiczne").series("ceramika"),
                ev("s-2", "15:30", "16:30").title("Warsztaty ceramiczne (grupa II)").series("ceramika"),
                // prawdziwy zamiennik
                ev("other", "12:00", "13:00").title("Koncert kolęd")), params(adult()), null);

        List<String> inPlan = plan.scheduled().stream().map(DayPlan.ScheduledEvent::eventId).toList();
        assertThat(inPlan).hasSize(2);
        List<String> alt = alternatives(plan).stream().map(PlanResponse.Alternative::eventId).toList();
        assertThat(alt).doesNotContainAnyElementsOf(inPlan);
        if (inPlan.contains("gak-1")) {
            assertThat(alt).doesNotContain("trojmiasto-9");
        }
        assertThat(alt).doesNotContain("s-1", "s-2");
        assertThat(alt).contains("other");
    }

    @Test
    void planDoesNotContainTheSameTitleTwice() {
        // Ten sam film w dwóch kinach o różnych godzinach - w planie tylko raz.
        List<String> ids = planIds(adult(),
                ev("kino-a", "12:00", "13:30").title("Mój pies Barry - mikołajkowe seanse z konkursami HDD"),
                ev("kino-b", "15:00", "16:30").title("Mój pies Barry – mikołajkowe seanse z konkursami").at(PlannerFixtures.FAR));
        assertThat(ids).hasSize(1);
    }

    @Test
    void twoAlternativesForOneEventAreDifferentEvents() {
        DayPlan plan = new DayPlanner().plan(PlannerFixtures.build(
                ev("main", "12:00", "13:00").title("Spotkanie autorskie").category("literatura"),
                ev("alt-a", "12:00", "13:00").title("Bajki z królestwa Lailonii").indoor(true),
                ev("alt-b", "12:30", "13:30").title("Bajki z królestwa Lailonii").indoor(true),
                ev("alt-c", "12:00", "13:00").title("Koncert kolęd")), params(adult().withMaxEvents(1)), null);
        List<PlanResponse.Alternative> alt = alternatives(plan);
        assertThat(alt).hasSize(2);
        assertThat(SameEvent.similarTitles(SameEvent.titleWords(alt.get(0).title()), SameEvent.titleWords(alt.get(1).title())))
                .isFalse();
    }

    @Test
    void similarTitlesRule() {
        assertThat(SameEvent.similarTitles(SameEvent.titleWords("„Danka złodziejka świąt” | Teatr Barnaby"),
                SameEvent.titleWords("Spektakl \"Danka złodziejka świąt\", Teatr Barnaby, familijny"))).isTrue();
        assertThat(SameEvent.similarTitles(SameEvent.titleWords("Koncert"), SameEvent.titleWords("Koncert kolęd"))).isFalse();
        // odmiana nazwiska w dwóch ogłoszeniach tej samej wystawy
        assertThat(SameEvent.similarTitles(SameEvent.titleWords("Daria Ziółkowska / Słomiany korowód marzeń o pięknym istnieniu"),
                SameEvent.titleWords("Wystawa Darii Ziółkowskiej | Słomiany korowód marzeń o pięknym istnieniu"))).isTrue();
        assertThat(SameEvent.similarTitles(SameEvent.titleWords("Spotkanie autorskie z Martą Nowicką-Gawior"),
                SameEvent.titleWords("Spotkanie autorskie z Moniką Milewską"))).isFalse();
        assertThat(SameEvent.similarTitles(SameEvent.titleWords("Ceramiczne skrzaty | Mikołajki ECS"),
                SameEvent.titleWords("Piernikowa rodzina | Mikołajki w ECS"))).isFalse();
    }
}
