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
}
