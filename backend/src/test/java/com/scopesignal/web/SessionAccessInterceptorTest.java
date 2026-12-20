package com.scopesignal.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.SessionState;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.service.SessionStore;

class SessionAccessInterceptorTest {

    private static final String ID = "11111111-1111-4111-8111-111111111111";

    private SessionStore storeWithSession(String token) {
        SessionStore store = new SessionStore();
        AnalysisResult analysis = new AnalysisResult(
                "summary", List.of(), List.of(), List.of(), List.of(), "test-model", Instant.now().toString());
        store.put(new SessionState(ID, Instant.now(), "Build a website.", analysis, SessionTokens.hashToken(token)));
        return store;
    }

    private MockMvc mvc(SessionStore store) {
        return MockMvcBuilders.standaloneSetup(new TestController())
                .addInterceptors(new SessionAccessInterceptor(store))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void validTokenAllowsReadingAndChangingTheSession() throws Exception {
        String token = SessionTokens.newAccessToken();
        MockMvc mvc = mvc(storeWithSession(token));

        mvc.perform(get("/api/analyses/" + ID).header(SessionAccessInterceptor.TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ID));
        mvc.perform(put("/api/analyses/" + ID + "/brief").header(SessionAccessInterceptor.TOKEN_HEADER, token))
                .andExpect(status().isOk());
    }

    @Test
    void missingOrWrongTokenCannotReadOrChangeTheSession() throws Exception {
        MockMvc mvc = mvc(storeWithSession(SessionTokens.newAccessToken()));

        mvc.perform(get("/api/analyses/" + ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        mvc.perform(get("/api/analyses/" + ID).header(SessionAccessInterceptor.TOKEN_HEADER, "wrong-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        mvc.perform(put("/api/analyses/" + ID + "/brief").header(SessionAccessInterceptor.TOKEN_HEADER, "wrong-token"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/analyses/" + ID + "/review"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownOrMalformedSessionIdsAreNotFound() throws Exception {
        String token = SessionTokens.newAccessToken();
        MockMvc mvc = mvc(storeWithSession(token));

        for (String bad : new String[] {
                "22222222-2222-4222-8222-222222222222", "s-1", "not-a-uuid", "../../etc/passwd",
                "11111111-1111-4111-8111-11111111111G"}) {
            mvc.perform(get("/api/analyses/" + bad).header(SessionAccessInterceptor.TOKEN_HEADER, token))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }
    }

    @Test
    void createAnalysisNeedsNoSessionToken() throws Exception {
        MockMvc mvc = mvc(new SessionStore());

        mvc.perform(post("/api/analyses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value("yes"));
    }

    @RestController
    @RequestMapping("/api/analyses")
    static class TestController {

        @PostMapping
        Map<String, String> create() {
            return Map.of("created", "yes");
        }

        @GetMapping("/{id}")
        Map<String, String> get(@PathVariable String id) {
            return Map.of("id", id);
        }

        @PutMapping("/{id}/brief")
        Map<String, String> put(@PathVariable String id) {
            return Map.of("id", id);
        }

        @PostMapping("/{id}/review")
        Map<String, String> review(@PathVariable String id) {
            return Map.of("id", id);
        }
    }
}
