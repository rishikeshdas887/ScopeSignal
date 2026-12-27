package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.service.RateLimiter;

class RateLimitInterceptorTest {

    private static final String SESSION_ID = "11111111-1111-4111-8111-111111111111";
    private long now;
    private final RateLimiter limiter = new RateLimiter(() -> now);

    private MockMvc mvc(int analysisLimit, int clientLimit, int sessionWriteLimit, boolean trustForwarded) {
        RateLimitInterceptor interceptor = new RateLimitInterceptor(
                limiter, analysisLimit, Duration.ofSeconds(60),
                clientLimit, Duration.ofSeconds(60),
                sessionWriteLimit, Duration.ofSeconds(60),
                trustForwarded);
        return MockMvcBuilders.standaloneSetup(new TestController())
                .addInterceptors(interceptor)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    private static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder builder, String remoteAddr) {
        return builder.with(request -> {
            request.setRemoteAddr(remoteAddr);
            return request;
        });
    }

    @Test
    void analysisRequestsAreLimitedPerClientWith429AndRetryAfter() throws Exception {
        MockMvc mvc = mvc(2, 20, 20, false);

        mvc.perform(post("/api/analyses")).andExpect(status().isOk());
        mvc.perform(post("/api/analyses")).andExpect(status().isOk());
        mvc.perform(post("/api/analyses"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.error.message").value(
                        "Too many requests. Please wait 30 seconds and try again."))
                .andExpect(jsonPath("$.error.fields").isMap());

        // Another client address has its own limit.
        mvc.perform(from(post("/api/analyses"), "10.0.0.9")).andExpect(status().isOk());

        // After the wait time the client can analyse again.
        now += Duration.ofSeconds(30).toNanos();
        mvc.perform(post("/api/analyses")).andExpect(status().isOk());
    }

    @Test
    void otherApiCallsAreLimitedPerClientAndHealthIsExempt() throws Exception {
        MockMvc mvc = mvc(10, 3, 20, false);

        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/analyses/" + SESSION_ID)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/analyses/" + SESSION_ID))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));

        for (int i = 0; i < 6; i++) {
            mvc.perform(get("/api/health")).andExpect(status().isOk());
        }
        int optionsStatus = mvc.perform(options("/api/analyses")).andReturn().getResponse().getStatus();
        assertThat(optionsStatus).isNotEqualTo(429);
    }

    @Test
    void sessionChangesAreLimitedPerSession() throws Exception {
        MockMvc mvc = mvc(10, 20, 2, false);

        mvc.perform(put("/api/analyses/" + SESSION_ID + "/brief")).andExpect(status().isOk());
        mvc.perform(put("/api/analyses/" + SESSION_ID + "/brief")).andExpect(status().isOk());
        mvc.perform(put("/api/analyses/" + SESSION_ID + "/brief"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));

        // Reads of the session still work, and another session is unaffected.
        mvc.perform(get("/api/analyses/" + SESSION_ID)).andExpect(status().isOk());
        mvc.perform(put("/api/analyses/22222222-2222-4222-8222-222222222222/brief")).andExpect(status().isOk());
    }

    @Test
    void forwardedHeaderIsIgnoredUntilTrusted() throws Exception {
        MockMvc untrusted = mvc(2, 20, 20, false);
        untrusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.1")).andExpect(status().isOk());
        untrusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.2")).andExpect(status().isOk());
        untrusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.3"))
                .andExpect(status().isTooManyRequests());

        now = 0;
        RateLimiter fresh = new RateLimiter(() -> now);
        RateLimitInterceptor trustedInterceptor = new RateLimitInterceptor(fresh, 2, Duration.ofSeconds(60),
                20, Duration.ofSeconds(60), 20, Duration.ofSeconds(60), true);
        MockMvc trusted = MockMvcBuilders.standaloneSetup(new TestController())
                .addInterceptors(trustedInterceptor)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
        trusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.1, 10.0.0.1")).andExpect(status().isOk());
        trusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.1")).andExpect(status().isOk());
        trusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.1"))
                .andExpect(status().isTooManyRequests());
        trusted.perform(post("/api/analyses").header("X-Forwarded-For", "1.1.1.2")).andExpect(status().isOk());
    }

    @Test
    void portalWritesAndModerationAttemptsHaveDedicatedBuckets() throws Exception {
        MockMvc mvc = mvc(1000, 1000, 1000, false);

        // Portal writes: 30 per client per minute, independent per client address.
        for (int i = 0; i < 30; i++) {
            mvc.perform(put("/api/client/token-abc/draft")).andExpect(status().isOk());
        }
        mvc.perform(put("/api/client/token-abc/draft"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));
        mvc.perform(from(put("/api/client/token-abc/draft"), "10.9.9.9")).andExpect(status().isOk());

        // Moderation key guessing: 10 attempts per client per minute.
        for (int i = 0; i < 10; i++) {
            mvc.perform(from(post("/api/insights/feedback/fb-1/moderation"), "10.9.9.10"))
                    .andExpect(status().isOk());
        }
        mvc.perform(from(post("/api/insights/feedback/fb-1/moderation"), "10.9.9.10"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));
        // A different client address still has its own moderation attempts.
        mvc.perform(from(post("/api/insights/feedback/fb-1/moderation"), "10.9.9.11"))
                .andExpect(status().isOk());
    }

    @RestController
    static class TestController {

        @PostMapping("/api/analyses")
        Map<String, String> create() {
            return Map.of("created", "yes");
        }

        @GetMapping("/api/analyses/{id}")
        Map<String, String> get(@PathVariable String id) {
            return Map.of("id", id);
        }

        @PutMapping("/api/analyses/{id}/brief")
        Map<String, String> put(@PathVariable String id) {
            return Map.of("id", id);
        }

        @GetMapping("/api/health")
        Map<String, String> health() {
            return Map.of("status", "UP");
        }

        @PutMapping("/api/client/{token}/draft")
        Map<String, String> draft(@PathVariable String token) {
            return Map.of("status", "saved");
        }

        @PostMapping("/api/insights/feedback/{feedbackId}/moderation")
        Map<String, String> moderation(@PathVariable String feedbackId) {
            return Map.of("status", "PUBLISHED");
        }
    }
}
