package pl.smartapp.backend.groups;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Grupy: uprawnienia, zaproszenia, wychodzenie z podopiecznymi, przekazanie własności. */
class GroupIntegrationTest extends ApiTestSupport {

    @Test
    void createListAndDetails() throws Exception {
        User owner = register("Ania");
        UUID group = createGroup(owner, "Rodzina Nowaków");
        perform(get("/api/groups"), owner)
                .andExpect(jsonPath("$[?(@.id == '" + group + "')].myRole").value("OWNER"))
                .andExpect(jsonPath("$[?(@.id == '" + group + "')].memberCount").value(1));
        perform(get("/api/groups/" + group), owner)
                .andExpect(jsonPath("$.name").value("Rodzina Nowaków"))
                .andExpect(jsonPath("$.invite").value(nullValue()))
                .andExpect(jsonPath("$.members", hasSize(1)))
                .andExpect(jsonPath("$.members[0].mine").value(true))
                .andExpect(jsonPath("$.members[0].role").value("OWNER"));
    }

    @Test
    void permissionMatrix() throws Exception {
        User owner = register("Właściciel");
        User member = register("Członek");
        User stranger = register("Obcy");
        UUID group = createGroup(owner, "Znajomi");
        join(member, inviteCode(owner, group));
        UUID ownersChild = createDependent(owner, Map.of("displayName", "Dziecko", "relation", "CHILD"));
        UUID strangersChild = createDependent(stranger, Map.of("displayName", "Obce dziecko", "relation", "CHILD"));

        // obcy: grupy "nie ma"
        perform(get("/api/groups/" + group), stranger).andExpect(status().isNotFound());
        perform(patch("/api/groups/" + group), stranger, Map.of("name", "Przejęta")).andExpect(status().isNotFound());
        perform(delete("/api/groups/" + group), stranger).andExpect(status().isNotFound());
        perform(post("/api/groups/" + group + "/invite-code"), stranger).andExpect(status().isNotFound());
        perform(post("/api/groups/" + group + "/leave"), stranger).andExpect(status().isNotFound());
        perform(post("/api/groups/" + group + "/members"), stranger, Map.of("profileId", strangersChild))
                .andExpect(status().isNotFound());

        // członek: widzi grupę, ale nie zarządza nią
        perform(get("/api/groups/" + group), member).andExpect(status().isOk());
        perform(patch("/api/groups/" + group), member, Map.of("name", "Zmiana")).andExpect(status().isForbidden());
        perform(post("/api/groups/" + group + "/invite-code"), member).andExpect(status().isForbidden());
        perform(delete("/api/groups/" + group), member).andExpect(status().isForbidden());
        perform(delete("/api/groups/" + group + "/members/" + owner.profileId()), member)
                .andExpect(status().isForbidden());
        // cudzego podopiecznego nie da się dodać (także jako członek grupy)
        perform(post("/api/groups/" + group + "/members"), member, Map.of("profileId", ownersChild))
                .andExpect(status().isNotFound());

        // właściciel
        perform(patch("/api/groups/" + group), owner, Map.of("name", "Przyjaciele"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Przyjaciele"));
        perform(delete("/api/groups/" + group), owner).andExpect(status().isNoContent());
        perform(get("/api/groups/" + group), member).andExpect(status().isNotFound());
    }

    @Test
    void joinByCode() throws Exception {
        User owner = register("Ania");
        User friend = register("Basia");
        UUID group = createGroup(owner, "Spacery");
        String code = inviteCode(owner, group);
        assertThat(code).matches("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}");
        perform(get("/api/groups/" + group), owner).andExpect(jsonPath("$.invite.code").value(code));

        // wielkość liter i myślnik nie mają znaczenia (kod dyktowany przez telefon / przepisany z linku)
        String typed = code.substring(0, 4).toLowerCase() + "-" + code.substring(4);
        perform(post("/api/groups/join"), friend, Map.of("code", typed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myRole").value("MEMBER"))
                .andExpect(jsonPath("$.invite").value(nullValue())) // członek nie widzi kodu
                .andExpect(jsonPath("$.members", hasSize(2)));
        // ponowne dołączenie nic nie psuje
        perform(post("/api/groups/join"), friend, Map.of("code", code)).andExpect(status().isOk());
        assertThat(memberIds(owner, group)).hasSize(2);

        perform(post("/api/groups/join"), friend, Map.of("code", "ZZZZZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITE_CODE_INVALID"));
    }

    @Test
    void expiredCodeIsRejected() throws Exception {
        User owner = register("Ania");
        User late = register("Spóźniony");
        UUID group = createGroup(owner, "Kino");
        String code = inviteCode(owner, group);
        jdbc.update("UPDATE user_group SET invite_code_expires_at = now() - interval '1 minute' WHERE id = ?", group);

        perform(post("/api/groups/join"), late, Map.of("code", code))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_CODE_EXPIRED"));
    }

    @Test
    void regeneratingCodeInvalidatesThePreviousOne() throws Exception {
        User owner = register("Ania");
        User friend = register("Basia");
        UUID group = createGroup(owner, "Teatr");
        String oldCode = inviteCode(owner, group);
        String newCode = inviteCode(owner, group);
        assertThat(newCode).isNotEqualTo(oldCode);

        perform(post("/api/groups/join"), friend, Map.of("code", oldCode)).andExpect(status().isNotFound());
        perform(post("/api/groups/join"), friend, Map.of("code", newCode)).andExpect(status().isOk());
    }

    @Test
    void guardianLeavesTogetherWithDependents() throws Exception {
        User owner = register("Ania");
        User guardian = register("Tomek");
        UUID group = createGroup(owner, "Rodzina");
        join(guardian, inviteCode(owner, group));
        UUID son = createDependent(guardian, Map.of("displayName", "Syn", "relation", "CHILD"));
        UUID grandma = createDependent(guardian, Map.of("displayName", "Babcia", "relation", "SENIOR"));
        addToGroup(guardian, group, son);
        addToGroup(guardian, group, grandma);
        perform(get("/api/groups/" + group), owner)
                .andExpect(jsonPath("$.members", hasSize(4)))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + son + "')].guardianProfileId")
                        .value(guardian.profileId().toString()));

        // opiekun usuwa swojego podopiecznego
        perform(delete("/api/groups/" + group + "/members/" + grandma), guardian).andExpect(status().isNoContent());
        assertThat(memberIds(owner, group)).hasSize(3);

        perform(post("/api/groups/" + group + "/leave"), guardian).andExpect(status().isNoContent());
        assertThat(memberIds(owner, group)).containsExactly(owner.profileId().toString());
        // podopieczny nadal istnieje - wyszedł tylko z grupy
        perform(get("/api/me/dependents/" + son), guardian).andExpect(status().isOk());
    }

    @Test
    void ownerRemovingUserRemovesTheirDependentsToo() throws Exception {
        User owner = register("Ania");
        User guardian = register("Tomek");
        UUID group = createGroup(owner, "Rodzina");
        join(guardian, inviteCode(owner, group));
        UUID son = createDependent(guardian, Map.of("displayName", "Syn", "relation", "CHILD"));
        addToGroup(guardian, group, son);

        perform(delete("/api/groups/" + group + "/members/" + owner.profileId()), owner)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("USE_LEAVE"));
        perform(delete("/api/groups/" + group + "/members/" + guardian.profileId()), owner)
                .andExpect(status().isNoContent());
        assertThat(memberIds(owner, group)).containsExactly(owner.profileId().toString());
        perform(get("/api/groups/" + group), guardian).andExpect(status().isNotFound());
    }

    @Test
    void ownershipPassesToLongestPresentUser() throws Exception {
        User owner = register("Ania");
        User first = register("Pierwsza");
        User second = register("Drugi");
        UUID group = createGroup(owner, "Znajomi");
        String code = inviteCode(owner, group);
        join(first, code);
        join(second, code);
        UUID ownersChild = createDependent(owner, Map.of("displayName", "Dziecko Ani", "relation", "CHILD"));
        addToGroup(owner, group, ownersChild);

        perform(post("/api/groups/" + group + "/leave"), owner).andExpect(status().isNoContent());

        perform(get("/api/groups/" + group), first)
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.members", hasSize(2))); // dziecko Ani wyszło razem z nią
        perform(get("/api/groups/" + group), second).andExpect(jsonPath("$.myRole").value("MEMBER"));
        perform(patch("/api/groups/" + group), first, Map.of("name", "Nowa nazwa")).andExpect(status().isOk());
    }

    @Test
    void lastUserLeavingDeletesGroup() throws Exception {
        User owner = register("Samotny");
        UUID child = createDependent(owner, Map.of("displayName", "Dziecko", "relation", "CHILD"));
        UUID group = createGroup(owner, "Ja i dziecko");
        addToGroup(owner, group, child);

        perform(post("/api/groups/" + group + "/leave"), owner).andExpect(status().isNoContent());
        Integer groups = jdbc.queryForObject("SELECT count(*) FROM user_group WHERE id = ?", Integer.class, group);
        assertThat(groups).isZero();
    }

    @Test
    void deletingOwnerAccountTransfersOwnership() throws Exception {
        User owner = register("Ania");
        User member = register("Basia");
        UUID group = createGroup(owner, "Rodzina");
        join(member, inviteCode(owner, group));

        perform(delete("/api/me"), owner).andExpect(status().isNoContent());

        perform(get("/api/groups/" + group), member)
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.members", hasSize(1)));
    }

    @Test
    void hiddenNeedsAreNotShownInGroupDetails() throws Exception {
        User hidden = register("Ukrywam");
        User open = register("Pokazuję");
        User viewer = register("Patrzę");
        giveConsent(hidden);
        giveConsent(open);
        updateProfile(hidden, Map.of("displayName", "Ukrywam", "labels",
                List.of("interest.muzyka", "need.wheelchair"), "note", "prywatna notatka"))
                .andExpect(status().isOk());
        updateProfile(open, Map.of("displayName", "Pokazuję", "labels",
                List.of("need.induction_loop"), "needsVisibleToGroups", true))
                .andExpect(status().isOk());
        UUID child = createDependent(hidden, Map.of("displayName", "Dziecko", "relation", "CHILD",
                "labels", List.of("need.gluten_free"), "note", "notatka o dziecku"));
        UUID group = createGroup(hidden, "Mieszana");
        String code = inviteCode(hidden, group);
        join(open, code);
        join(viewer, code);
        addToGroup(hidden, group, child);

        String path = "/api/groups/" + group;
        perform(get(path), viewer)
                .andExpect(jsonPath("$.members[?(@.profileId == '" + hidden.profileId() + "')].interests[0]")
                        .value("interest.muzyka"))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + hidden.profileId() + "')].needs")
                        .value(contains(nullValue())))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + hidden.profileId() + "')].needsHidden").value(true))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + hidden.profileId() + "')].note")
                        .value(contains(nullValue())))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + open.profileId() + "')].needs[0]")
                        .value("need.induction_loop"))
                // podopiecznego grupa widzi w całości
                .andExpect(jsonPath("$.members[?(@.profileId == '" + child + "')].needs[0]").value("need.gluten_free"))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + child + "')].note").value("notatka o dziecku"))
                .andExpect(jsonPath("$.members[?(@.profileId == '" + child + "')].visibility").value("FULL"));
        // właściciel profilu widzi swoje ograniczenia
        perform(get(path), hidden)
                .andExpect(jsonPath("$.members[?(@.profileId == '" + hidden.profileId() + "')].needs[0]")
                        .value("need.wheelchair"));
        // email nigdy nie trafia do szczegółów grupy
        String body = perform(get(path), viewer).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(hidden.email()).doesNotContain("prywatna notatka");
    }
}
