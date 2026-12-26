package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.AiExceptions.AiUnavailableException;
import com.scopesignal.ai.AiProvider;
import com.scopesignal.ai.AiReconciliationParser;
import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

class ResponseReconciliationTest {

    private static final String NUMBERED =
            "1. The launch date is 15 March 2027.\n2. We want a modern look.";

    private static final String AI_OK = "{\"answers\":["
            + "{\"questionId\":\"q-1\",\"state\":\"FULLY_ANSWERED\",\"evidenceQuote\":\"The launch date is 15 March 2027.\","
            + "\"interpretation\":\"The target delivery date is 15 March 2027.\","
            + "\"reason\":\"The client gave a specific calendar date.\","
            + "\"candidateDecision\":\"Launch on 15 March 2027.\",\"missingDetails\":[],\"conflictsWith\":[],"
            + "\"followUpQuestion\":\"\",\"followUpReason\":\"\"},"
            + "{\"questionId\":\"q-2\",\"state\":\"AMBIGUOUS\",\"evidenceQuote\":\"We want a modern look.\","
            + "\"interpretation\":\"The client wants a modern look without a clear design direction.\","
            + "\"reason\":\"The answer does not choose a design direction.\","
            + "\"candidateDecision\":\"\",\"missingDetails\":[\"Pick a visual direction\"],\"conflictsWith\":[],"
            + "\"followUpQuestion\":\"Which design direction do you prefer: minimal, bold imagery or dark contrast?\","
            + "\"followUpReason\":\"The design direction changes the layout and effort.\"}"
            + "]}";

    static final class FakeProvider implements AiProvider {
        private final String response;
        private final RuntimeException failure;
        String lastPayload;

        FakeProvider(String response, RuntimeException failure) {
            this.response = response;
            this.failure = failure;
        }

        @Override
        public String modelId() {
            return "fake-gemini";
        }

        @Override
        public String generateExtraction(String requestText) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean supportsReconciliation() {
            return true;
        }

        @Override
        public String generateReconciliation(String payloadJson) {
            this.lastPayload = payloadJson;
            if (failure != null) {
                throw failure;
            }
            return response;
        }
    }

    private record Harness(SessionStore store, String sessionId, ResponseService service,
                           QuestionService questions, BriefService brief, FakeProvider provider) {
    }

    private Harness harness(FakeProvider provider) {
        SessionStore store = new SessionStore();
        AnalysisService analysis = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        QuestionService questions = new QuestionService(store);
        BriefService brief = new BriefService(store);
        ResponseService service = new ResponseService(store, new ResponseReconciler(),
                new ScopeVersionService(),
                new ResponseReconciliationAdvisor(provider, new AiReconciliationParser()));
        String sessionId = analysis.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questions.approveAll(sessionId);
        return new Harness(store, sessionId, service, questions, brief, provider);
    }

    private static Requirement findRequirement(SessionState session) {
        return session.analysis().requirements().stream()
                .filter(r -> r.evidence() != null && r.evidence().sourceType() == SourceType.CLIENT_RESPONSE)
                .findFirst().orElse(null);
    }

    @Test
    void aiSuggestionsAreValidatedShownAndNeverAppliedWithoutReview() {
        Harness h = harness(new FakeProvider(AI_OK, null));
        int requirementsBefore = h.store().get(h.sessionId()).orElseThrow().analysis().requirements().size();
        int versionsBefore = h.store().get(h.sessionId()).orElseThrow().scopeVersions().size();

        List<ClientResponse> responses = h.service().addResponse(h.sessionId(), NUMBERED);
        SessionState afterResponse = h.store().get(h.sessionId()).orElseThrow();

        assertThat(responses).hasSize(1);
        ClientResponse response = responses.get(0);
        assertThat(response.engine()).isEqualTo(ResponseReconciliationAdvisor.AI_ENGINE);
        assertThat(h.provider().lastPayload)
                .contains("\"questions\"").contains("\"clientResponse\"")
                .doesNotContain("gemini-api-key");

        ResponseAnswer date = response.answers().get(0);
        assertThat(date.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(date.suggestedState()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(date.answerText()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(date.interpretation()).isEqualTo("The target delivery date is 15 March 2027.");
        assertThat(date.note()).contains("AI review").contains("Proposed decision").contains("Evidence");
        assertThat(date.appliedRequirementId()).isNull();

        ResponseAnswer modern = response.answers().get(1);
        assertThat(modern.questionId()).isEqualTo("q-2");
        assertThat(modern.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(modern.note()).contains("Missing: Pick a visual direction");

        // The AI follow-up is stored as an unapproved draft question, never sent to the client directly.
        ClarificationQuestion followUp = afterResponse.analysis().questions().stream()
                .filter(q -> q.id().equals("q-followup-" + modern.id())).findFirst().orElseThrow();
        assertThat(followUp.approved()).isFalse();
        assertThat(followUp.origin()).isEqualTo("AI_FOLLOW_UP");
        assertThat(followUp.text()).contains("Which design direction");

        // Nothing entered the approved scope automatically.
        assertThat(afterResponse.analysis().requirements()).hasSize(requirementsBefore);
        assertThat(findRequirement(afterResponse)).isNull();
        assertThat(afterResponse.scopeVersions()).hasSize(versionsBefore);

        // Freelancer review applies the answer, records a client-origin scope version, and keeps the draft follow-up text.
        h.service().updateAnswer(h.sessionId(), response.id(), date.id(), new AnswerUpdateRequest(
                ResponseAnswerState.FULLY_ANSWERED, "The launch date is 15 March 2027.",
                "The target delivery date is 15 March 2027.", true));
        SessionState afterApply = h.store().get(h.sessionId()).orElseThrow();
        Requirement applied = findRequirement(afterApply);
        assertThat(applied).isNotNull();
        assertThat(applied.status().name()).isEqualTo("CONFIRMED");
        assertThat(applied.evidence().sourceType()).isEqualTo(SourceType.CLIENT_RESPONSE);
        assertThat(applied.evidence().quote()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(afterApply.scopeVersions()).hasSize(versionsBefore + 1);
        assertThat(afterApply.scopeVersions().get(afterApply.scopeVersions().size() - 1).origin())
                .isEqualTo(ScopeVersionService.ORIGIN_CLIENT);

        h.service().updateAnswer(h.sessionId(), response.id(), modern.id(), new AnswerUpdateRequest(
                ResponseAnswerState.AMBIGUOUS, "We want a modern look.",
                "The client wants a modern look.", false));
        SessionState afterModern = h.store().get(h.sessionId()).orElseThrow();
        ClarificationQuestion followUpAfter = afterModern.analysis().questions().stream()
                .filter(q -> q.id().equals("q-followup-" + modern.id())).findFirst().orElseThrow();
        assertThat(followUpAfter.text()).contains("Which design direction");
    }

    @Test
    void aiFailureFallsBackToRuleReconcilerWithoutFailingTheResponse() {
        Harness h = harness(new FakeProvider(null, new AiUnavailableException("AI down")));
        int requirementsBefore = h.store().get(h.sessionId()).orElseThrow().analysis().requirements().size();

        List<ClientResponse> responses = h.service().addResponse(h.sessionId(), NUMBERED);

        assertThat(responses).hasSize(1);
        ClientResponse response = responses.get(0);
        assertThat(response.engine()).isEqualTo(ResponseReconciler.ENGINE);
        assertThat(response.answers().get(0).state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(response.answers().get(0).answerText()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(response.answers().get(0).note()).doesNotContain("AI review");
        assertThat(h.store().get(h.sessionId()).orElseThrow().analysis().requirements()).hasSize(requirementsBefore);
    }

    @Test
    void malformedAiOutputAlsoFallsBackToRules() {
        Harness h = harness(new FakeProvider("{\"answers\":[{\"questionId\":\"q-unknown\"}]}", null));
        List<ClientResponse> responses = h.service().addResponse(h.sessionId(), NUMBERED);
        assertThat(responses.get(0).engine()).isEqualTo(ResponseReconciler.ENGINE);
        assertThat(responses.get(0).answers().get(0).state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
    }

    @Test
    void aiMappingFallbackMapsAnUnnumberedResponseWithVerifiedEvidence() {
        String raw = "The launch will happen on 15 March 2027.";
        String ai = "{\"answers\":[{\"questionId\":\"q-1\",\"state\":\"FULLY_ANSWERED\","
                + "\"evidenceQuote\":\"15 March 2027\",\"interpretation\":\"The target delivery date is 15 March 2027.\","
                + "\"reason\":\"The client gave a date.\",\"candidateDecision\":\"\",\"missingDetails\":[],"
                + "\"conflictsWith\":[],\"followUpQuestion\":\"\",\"followUpReason\":\"\"}]}";
        Harness h = harness(new FakeProvider(ai, null));

        List<ClientResponse> responses = h.service().addResponse(h.sessionId(), raw);

        assertThat(responses).hasSize(1);
        ClientResponse response = responses.get(0);
        assertThat(response.rawText()).isEqualTo(raw);
        assertThat(response.engine()).isEqualTo(ResponseReconciliationAdvisor.AI_ENGINE);
        ResponseAnswer date = response.answers().get(0);
        assertThat(date.questionId()).isEqualTo("q-1");
        assertThat(date.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(date.answerText()).isEqualTo("15 March 2027");
        assertThat(raw).contains(date.answerText());
    }

    @Test
    void aiMappingFallbackRejectsAFabricatedQuoteAndKeepsTheRuleError() {
        String raw = "The launch will happen on 15 March 2027.";
        String ai = "{\"answers\":[{\"questionId\":\"q-1\",\"state\":\"FULLY_ANSWERED\","
                + "\"evidenceQuote\":\"20 April 2028\",\"interpretation\":\"Date.\","
                + "\"reason\":\"Clear.\",\"candidateDecision\":\"\",\"missingDetails\":[],\"conflictsWith\":[],"
                + "\"followUpQuestion\":\"\",\"followUpReason\":\"\"}]}";
        Harness h = harness(new FakeProvider(ai, null));

        assertThatThrownBy(() -> h.service().addResponse(h.sessionId(), raw))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.getMessage()).contains("Could not match the answers");
                });
        assertThat(h.store().get(h.sessionId()).orElseThrow().responses()).isEmpty();
    }

    @Test
    void explicitMappingStillWorksWhenAiIsUnavailable() {
        Harness h = harness(new FakeProvider(null, new AiUnavailableException("AI down")));
        String raw = "The launch date is 15 March 2027.";
        List<ClientResponse> responses = h.service().addResponse(h.sessionId(), raw,
                List.of(new ResponseAnswerInput("q-1", "The launch date is 15 March 2027.")));
        assertThat(responses.get(0).engine()).isEqualTo(ResponseReconciler.ENGINE);
        assertThat(responses.get(0).answers().get(0).state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
    }
}
