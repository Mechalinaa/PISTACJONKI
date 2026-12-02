package pl.smartapp.backend.planner;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Ages;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Interests;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelCount;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelRef;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Member;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Scalanie profilu połączonego z żądaniem planu - czysta logika, bez Springa i bazy. */
class ProfilePlanDefaultsTest {

    private static final Member ANIA = new Member(UUID.randomUUID(), "Ania", "SELF", null, 41);
    private static final Member ZOSIA = new Member(UUID.randomUUID(), "Zosia", "DEPENDENT", "CHILD", 4);
    private static final Member BABCIA = new Member(UUID.randomUUID(), "Krystyna", "DEPENDENT", "SENIOR", 68);

    private static LabelRef need(String code, boolean matchable) {
        return new LabelRef(code, code, matchable, Map.of());
    }

    private static LabelCount interest(String code, int count, Map<String, Object> mapping) {
        return new LabelCount(code, code, count, true, mapping);
    }

    private static CombinedProfileDto profile(List<Member> members, List<LabelRef> needs, Interests interests,
                                              List<String> languages, BigDecimal budget) {
        return new CombinedProfileDto(members, interests, needs, List.of(), budget, languages,
                new Ages(null, null, 0, Map.of()), List.of());
    }

    @Test
    void needsAreUnionAndUnknownLabelsAreSkipped() {
        PlanRequest request = PlanRequest.empty().withNeeds(List.of("slowWalk", "toilet"));
        CombinedProfileDto profile = profile(List.of(ANIA), List.of(
                need("need.wheelchair", true), need("need.accessible_toilet", true),
                need("need.stroller", false), need("need.gluten_free", false), need("need.elevator", true)),
                null, null, null);

        PlanRequest merged = ProfilePlanDefaults.apply(request, profile).request();

        assertThat(merged.needs()).containsExactly("slowWalk", "toilet", "wheelchair", "stroller");
    }

    @Test
    void signLanguageLabelMapsToPlannerNeed() {
        CombinedProfileDto profile = profile(List.of(ANIA), List.of(need("need.sign_language", true)), null, null, null);

        assertThat(ProfilePlanDefaults.apply(PlanRequest.empty(), profile).request().needs()).containsExactly("signLanguage");
    }

    @Test
    void profileInterestsOnlyWhenRequestHasNone_commonFirst() {
        Interests interests = new Interests(List.of("interest.teatr"), List.of(
                interest("interest.muzyka", 2, Map.of("category", List.of("muzyka"))),
                interest("interest.teatr", 3, Map.of("category", List.of("teatr"))),
                interest("interest.poznawanie_ludzi", 1, Map.of("anyOf", List.of(
                        Map.of("tags", List.of("integracja")), Map.of("category", List.of("spotkanie")))))));
        CombinedProfileDto profile = profile(List.of(ANIA), List.of(), interests, null, null);

        assertThat(ProfilePlanDefaults.apply(PlanRequest.empty(), profile).request().interests())
                .containsExactly("teatr", "muzyka", "integracja", "spotkanie");
        assertThat(ProfilePlanDefaults.apply(PlanRequest.empty().withInterests(List.of("kino")), profile)
                .request().interests()).containsExactly("kino");
    }

    @Test
    void childInGroupSetsAudienceButNotFamilyNeed() {
        CombinedProfileDto family = profile(List.of(ANIA, ZOSIA), List.of(), null, null, null);

        PlanRequest merged = ProfilePlanDefaults.apply(PlanRequest.empty(), family).request();

        assertThat(merged.audience()).isEqualTo("dzieci");
        assertThat(merged.needs()).doesNotContain("family"); // żadna etykieta profilu tego nie mówi
        assertThat(ProfilePlanDefaults.apply(PlanRequest.empty().withAudience("dorosli"), family)
                .request().audience()).isEqualTo("dorosli");
        assertThat(ProfilePlanDefaults.apply(PlanRequest.empty(),
                profile(List.of(ANIA, BABCIA), List.of(), null, null, null)).request().audience()).isNull();
    }

    @Test
    void childByAgeOnlyCountsWhenAgeIsKnown() {
        Member unknownAge = new Member(UUID.randomUUID(), "Ktoś", "DEPENDENT", "OTHER", null);
        Member twelve = new Member(UUID.randomUUID(), "Staś", "DEPENDENT", "OTHER", 12);

        assertThat(ProfilePlanDefaults.hasChild(List.of(ANIA, unknownAge))).isFalse();
        assertThat(ProfilePlanDefaults.hasChild(List.of(ANIA, twelve))).isTrue();
    }

    @Test
    void langAndBudgetFromProfileOnlyWhenMissing() {
        CombinedProfileDto profile = profile(List.of(ANIA), List.of(), null, List.of("en", "uk"), BigDecimal.ZERO);

        PlanRequest merged = ProfilePlanDefaults.apply(PlanRequest.empty(), profile).request();
        assertThat(merged.lang()).containsExactly("en", "uk");
        assertThat(merged.budget()).isEqualByComparingTo("0");

        PlanRequest own = PlanRequest.empty().withBudget(new BigDecimal("40")).withLang(List.of("pl"));
        PlanRequest kept = ProfilePlanDefaults.apply(own, profile).request();
        assertThat(kept.lang()).containsExactly("pl");
        assertThat(kept.budget()).isEqualByComparingTo("40");
    }

    @Test
    void noLanguagesOrBudgetInProfileLeavesNull() {
        PlanRequest merged = ProfilePlanDefaults.apply(PlanRequest.empty(),
                profile(List.of(ANIA), List.of(), null, null, null)).request();

        assertThat(merged.lang()).isNull();
        assertThat(merged.budget()).isNull(); // null = bez limitu, nie 0
    }

    @Test
    void personalizedForHasNamesOnlyAndSelectionIsKept() {
        UUID group = UUID.randomUUID();
        PlanRequest request = new PlanRequest(null, null, null, null, null, null, null, null, null, null, null, null,
                null, group);

        ProfilePlanDefaults.Result result = ProfilePlanDefaults.apply(request,
                profile(List.of(ANIA, ZOSIA), List.of(need("need.wheelchair", true)), null, null, null));

        assertThat(result.personalizedFor()).containsExactly("Ania", "Zosia");
        assertThat(result.request().groupId()).isEqualTo(group);
    }
}
