package pl.smartapp.backend.profiles;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Profil połączony. Scenariusz: rodzina Nowaków - Ania (ukrywa swoje ograniczenia), jej 4-letnia córka
 * (bez glutenu) i Tomek, który dołączył kodem.
 */
class CombinedProfileIntegrationTest extends ApiTestSupport {

    private User ania;
    private User tomek;
    private UUID daughter;
    private UUID group;

    @BeforeEach
    void setUp() throws Exception {
        ania = register("Ania");
        tomek = register("Tomek");
        giveConsent(ania);
        giveConsent(tomek);
        updateProfile(ania, Map.of("displayName", "Ania", "birthYear", 1985, "maxBudget", 50,
                "languages", List.of("pl", "en"),
                "labels", List.of("interest.muzyka", "interest.teatr", "need.wheelchair", "pref.indoor"),
                "needsVisibleToGroups", false))
                .andExpect(status().isOk());
        daughter = createDependent(ania, Map.of("displayName", "Zosia", "relation", "CHILD",
                "birthYear", currentYear() - 4,
                "labels", List.of("interest.muzyka", "need.gluten_free", "pref.indoor", "pref.family")));
        updateProfile(tomek, Map.of("displayName", "Tomek", "birthYear", 1983, "maxBudget", 30,
                "languages", List.of("pl", "uk"),
                "labels", List.of("interest.muzyka", "interest.sport", "need.induction_loop")))
                .andExpect(status().isOk());
        group = createGroup(ania, "Nowakowie");
        join(tomek, inviteCode(ania, group));
        addToGroup(ania, group, daughter);
    }

    @Test
    void wholeGroup() throws Exception {
        // Tomek planuje dla całej grupy - ukryte ograniczenie Ani (wózek) i tak trafia do needs
        perform(post("/api/profiles/combined"), tomek, Map.of("groupId", group))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members", hasSize(3)))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + daughter + "')].age").value(4))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + daughter + "')].kind").value("DEPENDENT"))
                .andExpect(jsonPath("$.interests.common", contains("interest.muzyka")))
                .andExpect(jsonPath("$.interests.all[0].code").value("interest.muzyka"))
                .andExpect(jsonPath("$.interests.all[0].count").value(3))
                .andExpect(jsonPath("$.interests.all[*].code",
                        containsInAnyOrder("interest.muzyka", "interest.teatr", "interest.sport")))
                .andExpect(jsonPath("$.needs[*].code",
                        contains("need.wheelchair", "need.induction_loop", "need.gluten_free")))
                .andExpect(jsonPath("$.needs[0].eventMapping['accessibility.wheelchair']").value(true))
                .andExpect(jsonPath("$.needs[0].matchable").value(true))
                .andExpect(jsonPath("$.preferences[0].code").value("pref.indoor"))
                .andExpect(jsonPath("$.preferences[0].count").value(2))
                .andExpect(jsonPath("$.maxBudgetPerPerson").value(30))
                .andExpect(jsonPath("$.languages", contains("pl"))) // Zosia bez języków - pomijana
                .andExpect(jsonPath("$.ages.min").value(4))
                .andExpect(jsonPath("$.ages.max").value(currentYear() - 1983))
                .andExpect(jsonPath("$.ages.unknownCount").value(0))
                .andExpect(jsonPath("$.ages.hasChildUnder['6']").value(true))
                .andExpect(jsonPath("$.ages.hasChildUnder['12']").value(true))
                .andExpect(jsonPath("$.unmatchableNeeds", contains("need.gluten_free")));
    }

    @Test
    void subsetJustMeAndMyChild() throws Exception {
        perform(post("/api/profiles/combined"), ania, Map.of("profileIds", List.of(ania.profileId(), daughter)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[*].profileId",
                        contains(ania.profileId().toString(), daughter.toString())))
                .andExpect(jsonPath("$.interests.common", contains("interest.muzyka")))
                .andExpect(jsonPath("$.needs[*].code", contains("need.wheelchair", "need.gluten_free")))
                .andExpect(jsonPath("$.needs[*].code", not(hasItem("need.induction_loop"))))
                .andExpect(jsonPath("$.languages", contains("en", "pl")))
                .andExpect(jsonPath("$.maxBudgetPerPerson").value(50));

        // ten sam podzbiór w kontekście grupy
        perform(post("/api/profiles/combined"), ania,
                Map.of("groupId", group, "profileIds", List.of(ania.profileId(), daughter)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members", hasSize(2)));
    }

    @Test
    void namesFollowLanguage() throws Exception {
        perform(post("/api/profiles/combined").param("lang", "en"), ania, Map.of("profileIds", List.of(daughter)))
                .andExpect(jsonPath("$.needs[0].name").value("Gluten-free"))
                .andExpect(jsonPath("$.languages").value(nullValue())); // nikt nie podał języków
    }

    @Test
    void cannotCombineInvisibleProfiles() throws Exception {
        User stranger = register("Obcy");
        UUID strangersChild = createDependent(stranger, Map.of("displayName", "Obce dziecko", "relation", "CHILD"));

        perform(post("/api/profiles/combined"), stranger, Map.of("profileIds", List.of(ania.profileId())))
                .andExpect(status().isNotFound());
        perform(post("/api/profiles/combined"), stranger, Map.of("groupId", group))
                .andExpect(status().isNotFound());
        perform(post("/api/profiles/combined"), ania, Map.of("profileIds", List.of(strangersChild)))
                .andExpect(status().isNotFound());
        // członek grupy widzi podopiecznego innego członka
        perform(post("/api/profiles/combined"), tomek, Map.of("profileIds", List.of(daughter, tomek.profileId())))
                .andExpect(status().isOk());
        // profil spoza wskazanej grupy
        perform(post("/api/profiles/combined"), ania,
                Map.of("groupId", group, "profileIds", List.of(strangersChild)))
                .andExpect(status().isNotFound());
        perform(post("/api/profiles/combined"), ania, Map.of())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_PROFILES"));
    }
}
