package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.AiExceptions.AiInvalidOutputException;
import com.scopesignal.ai.AiExceptions.AiTimeoutException;
import com.scopesignal.ai.AiOutputParser;
import com.scopesignal.ai.AiProvider;
import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.CreatedAnalysis;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SessionView;
import com.scopesignal.validation.EvidenceValidator;

public class AnalysisServiceTest {

    public static final String SAMPLE =
            "Hi, we need a modern five-page website built quickly for our small consulting business. "
                    + "The client will provide the content. We want it to look professional and attractive so visitors trust us.";

    private AnalysisService service(AiProvider provider) {
        return serviceWithStore(provider, new SessionStore());
    }

    public static AnalysisService serviceWithStore(AiProvider provider, SessionStore store) {
        return new AnalysisService(provider, new AiOutputParser(), new EvidenceValidator(),
                new AmbiguityDetector(), new MissingDecisionAnalyzer(), new QuestionBuilder(), store, 100, 20000);
    }

    private AnalysisService service() {
        return service(new MockAiProvider());
    }

    @Test
    void fullSliceReturnsClassifiedRequirementsWithVerifiedEvidence() {
        SessionView view = service().analyze(SAMPLE).session();

        assertThat(view.sessionId()).isNotBlank();
        assertThat(view.originalRequest()).isEqualTo(SAMPLE);
        assertThat(view.analysis().model()).isEqualTo("mock-heuristic-v1");
        assertThat(view.analysis().summary()).isNotBlank();

        Requirement pages = view.analysis().requirements().stream()
                .filter(r -> r.text().contains("five pages")).findFirst().orElseThrow();
        assertThat(pages.status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(pages.reviewState()).isEqualTo(ReviewState.ACCEPTED);
        assertThat(pages.evidence().verified()).isTrue();
        assertThat(SAMPLE).contains(pages.evidence().quote());

        assertThat(view.analysis().requirements()).anyMatch(r ->
                r.status() == RequirementStatus.UNCLEAR && r.text().contains("modern")
                        && SAMPLE.contains(r.evidence().quote()));

        assertThat(view.analysis().requirements()).anyMatch(r ->
                r.status() == RequirementStatus.MISSING && r.evidence().quote().isEmpty());

        assertThat(view.analysis().ambiguities()).anyMatch(a -> a.term().equals("modern"));
        assertThat(view.analysis().missingDecisions()).anyMatch(m -> m.description().contains("names of the pages"));
        assertThat(view.analysis().questions()).isNotEmpty();
    }

    @Test
    void getReturnsStoredSessionAndUnknownIdIsNotFound() {
        AnalysisService service = service();
        SessionView created = service.analyze(SAMPLE).session();

        assertThat(service.get(created.sessionId()).originalRequest()).isEqualTo(SAMPLE);

        assertThatThrownBy(() -> service.get("missing-id"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(api.code()).isEqualTo("NOT_FOUND");
                });
    }

    @Test
    void createdSessionHasRandomIdAndAccessTokenStoredOnlyAsHash() throws Exception {
        SessionStore store = new SessionStore();
        CreatedAnalysis created = serviceWithStore(new MockAiProvider(), store).analyze(SAMPLE);
        String id = created.session().sessionId();
        String token = created.accessToken();

        assertThat(id).matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        SessionState stored = store.get(id).orElseThrow();
        assertThat(stored.accessTokenMatches(token)).isTrue();
        assertThat(stored.accessTokenMatches(token + "x")).isFalse();
        assertThat(stored.accessTokenMatches(null)).isFalse();
        // The create response returns the token once. SessionView never carries it.
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(created.session());
        assertThat(json).doesNotContain(token).doesNotContain("accessToken");
    }

    @Test
    void invalidSessionIdFormatsAreNotFound() {
        AnalysisService service = service();
        service.analyze(SAMPLE);

        for (String bad : new String[] {"missing-id", "s-1", "../../etc/passwd", "00000000-0000-4000-8000-000000000000",
                "00000000-0000-4000-8000-00000000000G"}) {
            assertThatThrownBy(() -> service.get(bad))
                    .isInstanceOf(ApiException.class)
                    .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("NOT_FOUND"));
        }
    }

    @Test
    void originalRequestIsStoredExactlyAsSent() {
        String padded = "\n\n" + SAMPLE + "  \n";
        SessionView view = service().analyze(padded).session();
        assertThat(view.originalRequest()).isEqualTo(padded);
    }

    @Test
    void rejectsBlankRequest() {
        assertValidation(() -> service().analyze("   "), "Paste the client request");
    }

    @Test
    void rejectsNullRequest() {
        assertValidation(() -> service().analyze(null), "Paste the client request");
    }

    @Test
    void rejectsTooShortRequest() {
        assertValidation(() -> service().analyze("Build a website."), "too short");
    }

    @Test
    void rejectsTooLongRequest() {
        String huge = "a".repeat(20001);
        assertValidation(() -> service().analyze(huge), "too long");
    }

    @Test
    void rejectsControlCharacters() {
        assertValidation(() -> service().analyze(SAMPLE + "\u0000\u0007"), "control characters");
    }

    @Test
    void invalidAiOutputIsRejectedNotPatched() {
        AnalysisService service = service(new AiProvider() {
            @Override
            public String modelId() {
                return "broken";
            }

            @Override
            public String generateExtraction(String requestText) {
                return "{\"summary\": \"x\", \"requirements\": \"not-an-array\"}";
            }
        });

        assertThatThrownBy(() -> service.analyze(SAMPLE))
                .isInstanceOf(AiInvalidOutputException.class);
    }

    @Test
    void aiTimeoutPropagatesAsTimeout() {
        AnalysisService service = service(new AiProvider() {
            @Override
            public String modelId() {
                return "slow";
            }

            @Override
            public String generateExtraction(String requestText) {
                throw new AiTimeoutException("The AI service did not respond in time.");
            }
        });

        assertThatThrownBy(() -> service.analyze(SAMPLE))
                .isInstanceOf(AiTimeoutException.class);
    }

    private void assertValidation(Runnable action, String expectedMessagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.code()).isEqualTo("VALIDATION_FAILED");
                    assertThat(api.getMessage()).contains(expectedMessagePart);
                    assertThat(api.fields()).containsKey("requestText");
                });
    }
}
