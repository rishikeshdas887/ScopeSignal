package com.scopesignal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.error.ApiException;
import com.scopesignal.error.RateLimitedException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.InMemorySessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.service.FeedbackService;
import com.scopesignal.service.RateLimiter;
import com.scopesignal.service.SessionStore;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** Security events are logged without tokens, session ids, secret keys or client addresses. */
class SecurityLoggingTest {

    private static final String ID = "11111111-1111-4111-8111-111111111111";

    @Test
    void deniedSessionAccessIsLoggedWithoutTheTokenOrSessionId() throws Exception {
        SessionStore store = new SessionStore();
        AnalysisResult analysis = new AnalysisResult(
                "summary", List.of(), List.of(), List.of(), List.of(), "test-model", Instant.now().toString());
        String realToken = SessionTokens.newAccessToken();
        store.put(new SessionState(ID, Instant.now(), "Build a website.", analysis, SessionTokens.hashToken(realToken)));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new TinyController())
                .addInterceptors(new SessionAccessInterceptor(store))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();

        Logger logger = (Logger) LoggerFactory.getLogger(SessionAccessInterceptor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        String attackerToken = "attacker-token-DO-NOT-LOG-1234567890";
        try {
            mvc.perform(get("/api/analyses/" + ID).header(SessionAccessInterceptor.TOKEN_HEADER, attackerToken))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/analyses/22222222-2222-4222-8222-222222222222")
                            .header(SessionAccessInterceptor.TOKEN_HEADER, realToken))
                    .andExpect(status().isNotFound());
        } finally {
            logger.detachAppender(appender);
        }

        List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).anyMatch(m -> m.contains("Session access denied"));
        assertThat(messages).allSatisfy(m -> assertThat(m)
                .doesNotContain(attackerToken)
                .doesNotContain(realToken)
                .doesNotContain(ID));
    }

    @Test
    void deniedModerationIsLoggedWithoutTheSuppliedKeyOrFeedbackId() {
        FeedbackService service = new FeedbackService(null, new InMemorySessionRepository(), "correct-moderation-key");
        String feedbackId = UUID.randomUUID().toString();
        String suppliedKey = "attacker-moderation-key-DO-NOT-LOG";

        Logger logger = (Logger) LoggerFactory.getLogger(FeedbackService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        Throwable thrown;
        try {
            thrown = catchThrowable(() -> service.moderate(feedbackId, suppliedKey, true));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(thrown).isInstanceOf(ApiException.class);
        List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).anyMatch(m -> m.contains("Moderation access denied"));
        assertThat(messages).allSatisfy(m -> assertThat(m)
                .doesNotContain(suppliedKey)
                .doesNotContain("correct-moderation-key")
                .doesNotContain(feedbackId));
    }

    @Test
    void rateLimitLogNamesOnlyTheBucketType() throws Exception {
        RateLimitInterceptor interceptor = new RateLimitInterceptor(new RateLimiter(),
                5, Duration.ofSeconds(60), 1, Duration.ofSeconds(60),
                5, Duration.ofSeconds(60), false);
        String clientIp = "203.0.113.77";
        MockHttpServletRequest first = new MockHttpServletRequest("GET", "/api/analyses/" + ID);
        first.setRemoteAddr(clientIp);
        MockHttpServletRequest second = new MockHttpServletRequest("GET", "/api/analyses/" + ID);
        second.setRemoteAddr(clientIp);

        Logger logger = (Logger) LoggerFactory.getLogger(RateLimitInterceptor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        Throwable thrown;
        try {
            assertThat(interceptor.preHandle(first, new MockHttpServletResponse(), new Object())).isTrue();
            thrown = catchThrowable(
                    () -> interceptor.preHandle(second, new MockHttpServletResponse(), new Object()));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(thrown).isInstanceOf(RateLimitedException.class);
        List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).anyMatch(m -> m.contains("Rate limit reached for client bucket"));
        assertThat(messages).allSatisfy(m -> assertThat(m)
                .doesNotContain(clientIp)
                .doesNotContain(ID));
    }

    @RestController
    @RequestMapping("/api/analyses")
    static class TinyController {

        @GetMapping("/{id}")
        Map<String, String> get(@PathVariable String id) {
            return Map.of("id", id);
        }
    }
}
