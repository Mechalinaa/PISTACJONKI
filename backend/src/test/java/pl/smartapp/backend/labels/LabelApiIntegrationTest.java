package pl.smartapp.backend.labels;

import org.junit.jupiter.api.Test;
import pl.smartapp.backend.support.ApiTestSupport;

import java.util.List;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LabelApiIntegrationTest extends ApiTestSupport {

    @Test
    void dictionaryIsPublicAndTranslated() throws Exception {
        mvc.perform(get("/api/labels").param("lang", "uk"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code == 'interest.muzyka')].name").value("Музика"))
                .andExpect(jsonPath("$[?(@.code == 'need.wheelchair')].type").value("NEED"))
                .andExpect(jsonPath("$[?(@.code == 'need.wheelchair')].eventMapping['accessibility.wheelchair']").value(true))
                .andExpect(jsonPath("$[?(@.code == 'need.gluten_free')].matchable").value(false));
        mvc.perform(get("/api/labels"))
                .andExpect(jsonPath("$[?(@.code == 'interest.muzyka')].name").value("Muzyka"));
        mvc.perform(get("/api/labels").param("lang", "de"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_LANGUAGE"));
    }

    @Test
    void dictionaryCoversRequiredLabels() throws Exception {
        List<String> categories = List.of("muzyka", "teatr", "film", "wystawa", "warsztaty", "sport", "spacer",
                "spotkanie", "nauka", "taniec", "literatura");
        mvc.perform(get("/api/labels"))
                .andExpect(jsonPath("$[*].code", hasItems(categories.stream().map(c -> "interest." + c).toArray(String[]::new))))
                .andExpect(jsonPath("$[*].code", hasItems(
                        "need.wheelchair", "need.step_free", "need.elevator", "need.accessible_toilet",
                        "need.induction_loop", "need.sign_language", "need.stroller", "need.gluten_free",
                        "need.lactose_free", "need.quiet_place", "need.easy_language",
                        "pref.indoor", "pref.free_only", "pref.little_walking", "pref.morning", "pref.afternoon",
                        "pref.evening", "pref.family", "pref.seniors")));
    }
}
