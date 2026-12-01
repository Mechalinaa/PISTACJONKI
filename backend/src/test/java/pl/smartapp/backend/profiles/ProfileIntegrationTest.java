package pl.smartapp.backend.profiles;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profil własny, podopieczni, zgoda zdrowotna. */
class ProfileIntegrationTest extends ApiTestSupport {

    @Test
    void updatesOwnProfile() throws Exception {
        User user = register("Krystyna");
        updateProfile(user, Map.of(
                "displayName", "Pani Krystyna",
                "birthYear", 1950,
                "maxBudget", 30,
                "languages", List.of("PL", "en", "pl"),
                "labels", List.of("pref.afternoon", "interest.muzyka", "interest.spacer"),
                "note", "Lubię chóry",
                "needsVisibleToGroups", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Pani Krystyna"))
                .andExpect(jsonPath("$.age").value(currentYear() - 1950))
                .andExpect(jsonPath("$.languages", contains("pl", "en"))) // lower-case, bez duplikatów
                // kolejność słownika, niezależnie od kolejności w żądaniu
                .andExpect(jsonPath("$.labels", contains("interest.muzyka", "interest.spacer", "pref.afternoon")))
                .andExpect(jsonPath("$.needsVisibleToGroups").value(true));

        perform(get("/api/me/profile"), user)
                .andExpect(jsonPath("$.note").value("Lubię chóry"))
                .andExpect(jsonPath("$.maxBudget").value(30));
    }

    @Test
    void unknownLabelsAreListed() throws Exception {
        User user = register("Kuba");
        updateProfile(user, Map.of("displayName", "Kuba",
                "labels", List.of("interest.muzyka", "interest.opera", "need.teleportacja")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_LABELS"))
                .andExpect(jsonPath("$.invalidLabels", contains("interest.opera", "need.teleportacja")));
    }

    @Test
    void needLabelRequiresHealthDataConsent() throws Exception {
        User user = register("Marek");
        updateProfile(user, Map.of("displayName", "Marek", "labels", List.of("need.wheelchair")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HEALTH_DATA_CONSENT_REQUIRED"));
        perform(post("/api/me/dependents"), user, Map.of("displayName", "Tata", "relation", "SENIOR",
                "labels", List.of("need.induction_loop")))
                .andExpect(status().isConflict());

        perform(post("/api/me/consents/health-data"), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthDataConsent").value(true));
        updateProfile(user, Map.of("displayName", "Marek", "labels", List.of("need.wheelchair")))
                .andExpect(status().isOk());
        perform(get("/api/me"), user).andExpect(jsonPath("$.healthDataConsent").value(true));
    }

    @Test
    void withdrawingConsentRemovesNeedLabelsEverywhere() throws Exception {
        User user = register("Anna");
        giveConsent(user);
        updateProfile(user, Map.of("displayName", "Anna", "labels", List.of("interest.teatr", "need.step_free")))
                .andExpect(status().isOk());
        UUID child = createDependent(user, Map.of("displayName", "Zosia", "relation", "CHILD",
                "labels", List.of("interest.taniec", "need.gluten_free")));

        perform(delete("/api/me/consents/health-data"), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthDataConsent").value(false));

        perform(get("/api/me/profile"), user).andExpect(jsonPath("$.labels", contains("interest.teatr")));
        perform(get("/api/me/dependents/" + child), user).andExpect(jsonPath("$.labels", contains("interest.taniec")));
    }

    @Test
    void dependentCrudIsGuardianOnly() throws Exception {
        User guardian = register("Mama");
        User stranger = register("Obcy");
        UUID child = createDependent(guardian, Map.of("displayName", "Staś", "relation", "CHILD",
                "birthYear", currentYear() - 5, "labels", List.of("interest.film")));

        perform(get("/api/me/dependents"), guardian)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].kind").value("DEPENDENT"))
                .andExpect(jsonPath("$[0].relation").value("CHILD"))
                .andExpect(jsonPath("$[0].age").value(5));

        Map<String, Object> update = Map.of("displayName", "Staś", "relation", "CHILD", "labels", List.of());
        perform(get("/api/me/dependents/" + child), stranger).andExpect(status().isNotFound());
        perform(put("/api/me/dependents/" + child), stranger, update).andExpect(status().isNotFound());
        perform(delete("/api/me/dependents/" + child), stranger).andExpect(status().isNotFound());
        perform(get("/api/me/dependents"), stranger).andExpect(jsonPath("$", hasSize(0)));

        perform(put("/api/me/dependents/" + child), guardian, update)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.labels", hasSize(0)))
                .andExpect(jsonPath("$.birthYear").value(nullValue()));
        perform(delete("/api/me/dependents/" + child), guardian).andExpect(status().isNoContent());
        perform(get("/api/me/dependents/" + child), guardian).andExpect(status().isNotFound());
    }

    @Test
    void dependentValidationAndLimit() throws Exception {
        User guardian = register("Duża rodzina");
        perform(post("/api/me/dependents"), guardian, Map.of("displayName", "Bez relacji"))
                .andExpect(status().isBadRequest());
        perform(post("/api/me/dependents"), guardian, Map.of("displayName", "Z przyszłości", "relation", "CHILD",
                "birthYear", currentYear() + 1))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 10; i++) {
            createDependent(guardian, Map.of("displayName", "Dziecko " + i, "relation", "CHILD"));
        }
        Map<String, Object> eleventh = new HashMap<>(Map.of("displayName", "Jedenaste", "relation", "CHILD"));
        perform(post("/api/me/dependents"), guardian, eleventh)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPENDENT_LIMIT"));
    }

    @Test
    void deletingAccountRemovesDependentsAndMemberships() throws Exception {
        User owner = register("Właściciel");
        User leaving = register("Odchodzący");
        UUID dependent = createDependent(leaving, Map.of("displayName", "Babcia", "relation", "SENIOR"));
        UUID group = createGroup(owner, "Rodzina");
        join(leaving, inviteCode(owner, group));
        addToGroup(leaving, group, dependent);
        assertThat(memberIds(owner, group)).hasSize(3);

        perform(delete("/api/me"), leaving).andExpect(status().isNoContent());

        assertThat(memberIds(owner, group))
                .containsExactly(owner.profileId().toString());
        Integer profilesLeft = jdbc.queryForObject(
                "SELECT count(*) FROM person_profile WHERE user_id = ? OR guardian_user_id = ?",
                Integer.class, leaving.id(), leaving.id());
        assertThat(profilesLeft).isZero();
        perform(get("/api/groups/" + group), owner)
                .andExpect(jsonPath("$.members[*].role", containsInAnyOrder("OWNER")));
    }
}
