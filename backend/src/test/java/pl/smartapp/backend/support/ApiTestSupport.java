package pl.smartapp.backend.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pl.smartapp.backend.TestcontainersConfiguration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Wspólna baza testów kont, profili i grup. Te same adnotacje co w EventApiIntegrationTest,
 * więc Spring używa jednego, zbuforowanego kontekstu (i jednego kontenera PostgreSQL).
 * Każdy test tworzy własnych użytkowników z losowymi emailami - testy nie zależą od kolejności.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class ApiTestSupport {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JsonMapper jsonMapper;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected FakeGoogleIdTokenDecoder fakeGoogle;

    /** Zalogowany użytkownik testowy: token + id profilu własnego. */
    protected record User(String token, String email, UUID id, UUID profileId) {
    }

    protected static String randomEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    protected static int currentYear() {
        return Year.now(ZoneId.of("Europe/Warsaw")).getValue();
    }

    protected User register(String displayName) throws Exception {
        String email = randomEmail();
        String body = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "tajne-haslo-123", "displayName", displayName))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return new User(JsonPath.read(body, "$.token"), email,
                UUID.fromString(JsonPath.read(body, "$.me.id")),
                UUID.fromString(JsonPath.read(body, "$.me.profile.id")));
    }

    protected void giveConsent(User user) throws Exception {
        perform(post("/api/me/consents/health-data"), user).andExpect(status().isOk());
    }

    protected ResultActions updateProfile(User user, Map<String, Object> body) throws Exception {
        return perform(put("/api/me/profile"), user, body);
    }

    protected UUID createDependent(User guardian, Map<String, Object> body) throws Exception {
        String response = perform(post("/api/me/dependents"), guardian, body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    protected UUID createGroup(User owner, String name) throws Exception {
        String response = perform(post("/api/groups"), owner, Map.of("name", name))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    protected String inviteCode(User owner, UUID groupId) throws Exception {
        return read(perform(post("/api/groups/" + groupId + "/invite-code"), owner).andExpect(status().isOk()), "$.code");
    }

    protected void join(User user, String code) throws Exception {
        perform(post("/api/groups/join"), user, Map.of("code", code)).andExpect(status().isOk());
    }

    protected void addToGroup(User guardian, UUID groupId, UUID dependentId) throws Exception {
        perform(post("/api/groups/" + groupId + "/members"), guardian, Map.of("profileId", dependentId))
                .andExpect(status().isOk());
    }

    protected List<String> memberIds(User viewer, UUID groupId) throws Exception {
        return read(perform(get("/api/groups/" + groupId), viewer).andExpect(status().isOk()), "$.members[*].profileId");
    }

    // ---------- HTTP ----------

    protected ResultActions perform(MockHttpServletRequestBuilder request, User user) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + user.token()));
    }

    protected ResultActions perform(MockHttpServletRequestBuilder request, User user, Object body) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body)));
    }

    protected String json(Object body) {
        return jsonMapper.writeValueAsString(body);
    }

    protected static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }
}
