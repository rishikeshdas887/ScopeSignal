package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.SessionState;
import com.scopesignal.model.SourceType;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

class ResponseReconciliationRound3Test {

    private SessionStore store;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private ResponseService responseService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        questionService = new QuestionService(store);
        responseService = new ResponseService(store, new ResponseReconciler());
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questionService.approveAll(sessionId);
    }

    private String questionIdByText(String part) {
        return store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(q -> q.text().toLowerCase().contains(part.toLowerCase()))
                .findFirst().orElseThrow().id();
    }

    private SessionState state() {
        return store.get(sessionId).orElseThrow();
    }

    private ResponseAnswer answer(ClientResponse response, String questionId) {
        return response.answers().stream().filter(a -> a.questionId().equals(questionId))
                .findFirst().orElseThrow();
    }

    @Test
    void conflictAnalyzerCoversDatesRangesListsNumbersYesNoChoicesAndContradictions() {
        assertThat(ResponseConflictAnalyzer.dateConflict(
                "The launch deadline is 15 March 2027.", "The launch date is 20 April 2027.")).contains("does not fit");
        assertThat(ResponseConflictAnalyzer.dateConflict(
                "The launch deadline is 15 March 2027.", "The launch date is 10 March 2027.")).isNull();
        assertThat(ResponseConflictAnalyzer.dateConflict(
                "The work must be done between 1 March 2027 and 15 March 2027.",
                "We can deliver on 10 March 2027.")).isNull();
        assertThat(ResponseConflictAnalyzer.dateConflict(
                "The work must be done between 1 March 2027 and 15 March 2027.",
                "We can deliver on 20 March 2027.")).contains("does not fit");
        assertThat(ResponseConflictAnalyzer.dateConflict(
                "The project must finish within 30 days.", "It will take 60 days.")).contains("longer");

        assertThat(ResponseConflictAnalyzer.listConflict(
                "Deliverables: Home, About, Services, Contact",
                "Home, About, Services, Portfolio, Contact", "What pages are needed?")).contains("added");
        assertThat(ResponseConflictAnalyzer.listConflict(
                "Deliverables: Home, About, Services, Contact",
                "Home, About, Contact", "What pages are needed?")).contains("missing");
        assertThat(ResponseConflictAnalyzer.listConflict(
                "Deliverables: Home, About, Services, Contact",
                "Contact, Services, About, Home", "What pages are needed?")).isNull();

        ClarificationQuestion pages = question("q-pages", "How many pages must the website have?",
                List.of(), null, List.of("req-pages"));
        Requirement fivePages = requirement("req-pages",
                "The website must contain five pages.", RequirementCategory.DELIVERABLE);
        assertThat(ResponseConflictAnalyzer.requirementConflict(pages, "We need 7 pages.", List.of(fivePages)))
                .contains("differs from req-pages");
        assertThat(ResponseConflictAnalyzer.requirementConflict(pages, "We need 5 pages.", List.of(fivePages)))
                .isNull();

        ClarificationQuestion approval = question("q-approval", "Must the client approve the design before launch?",
                List.of(), null, List.of("req-approval"));
        Requirement beforeLaunch = requirement("req-approval", "The launch date is 15 March 2027.",
                RequirementCategory.DELIVERABLE);
        assertThat(ResponseConflictAnalyzer.requirementConflict(approval, "The launch date is 20 April 2027.",
                List.of(beforeLaunch))).contains("differs from req-approval");

        ClarificationQuestion choice = question("q-choice", "Which style do you prefer?",
                List.of("Minimal and typography-led", "Bold colours and large imagery"),
                com.scopesignal.model.AnswerType.SINGLE_CHOICE, List.of());
        ResponseAnswer previousChoice = new ResponseAnswer("a-old", "q-choice", choice.text(),
                "Minimal and typography-led", ResponseAnswerState.FULLY_ANSWERED,
                ResponseAnswerState.FULLY_ANSWERED, "Minimal style", "", List.of(), null);
        assertThat(ResponseConflictAnalyzer.previousConflict(choice, "Bold colours and large imagery",
                List.of(previousChoice))).contains("changed an earlier choice");

        ResponseAnswer previousYesNo = new ResponseAnswer("a-old", "q-approval", approval.text(),
                "Yes, the client must approve the design before launch.", ResponseAnswerState.FULLY_ANSWERED,
                ResponseAnswerState.FULLY_ANSWERED, "Yes", "", List.of(), null);
        assertThat(ResponseConflictAnalyzer.previousConflict(approval, "No, approval is not needed.",
                List.of(previousYesNo))).contains("changed an earlier yes/no decision");
        assertThat(ResponseConflictAnalyzer.previousConflict(approval, "Yes, definitely.",
                List.of(previousYesNo))).isNull();

        ResponseAnswer previousNumber = new ResponseAnswer("a-num", "q-pages", pages.text(),
                "5 pages", ResponseAnswerState.FULLY_ANSWERED, ResponseAnswerState.FULLY_ANSWERED,
                "Five pages", "", List.of(), null);
        assertThat(ResponseConflictAnalyzer.previousConflict(pages, "7 pages", List.of(previousNumber)))
                .contains("changed an earlier number");
        assertThat(ResponseConflictAnalyzer.previousConflict(pages, "5 pages", List.of(previousNumber)))
                .isNull();

        assertThat(ResponseConflictAnalyzer.internalContradiction(
                "Include a blog but do not include a blog.")).isTrue();
        assertThat(ResponseConflictAnalyzer.internalContradiction("Include a blog and a contact form.")).isFalse();
        assertThat(ResponseConflictAnalyzer.incomplete("Home page, About page, etc.")).isTrue();
        assertThat(ResponseConflictAnalyzer.incomplete("Home page, About page and Contact page.")).isFalse();
    }

    @Test
    void reviewerDecisionsAreTraceableValidAndIdempotent() {
        String dateQ = questionIdByText("target delivery date");
        String vagueQ = questionIdByText("attractive");
        ClientResponse response = responseService.addResponse(sessionId,
                "The launch date is 15 March 2027.\nWe want a clean, modern look.",
                List.of(new ResponseAnswerInput(dateQ, "The launch date is 15 March 2027."),
                        new ResponseAnswerInput(vagueQ, "We want a clean, modern look."))).get(0);
        ResponseAnswer date = answer(response, dateQ);
        ResponseAnswer vague = answer(response, vagueQ);
        assertThat(date.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(vague.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(date.decisionState()).isEqualTo(ResponseAnswer.DRAFT);
        assertThat(vague.decisionState()).isEqualTo(ResponseAnswer.DRAFT);

        // Settle before approval is rejected; reasons are required for negative and settle actions.
        assertApi(() -> responseService.updateAnswer(sessionId, response.id(), date.id(),
                        new AnswerUpdateRequest(date.state(), date.answerText(), date.interpretation(),
                                true, "SETTLE", "Final decision recorded")),
                HttpStatus.CONFLICT, "INVALID_TRANSITION");
        assertValidation(() -> responseService.updateAnswer(sessionId, response.id(), date.id(),
                        new AnswerUpdateRequest(date.state(), date.answerText(), date.interpretation(),
                                true, "REJECT", " ")), "reason", "reason");

        // Rejecting an answer never adds it to the scope.
        List<ClientResponse> rejected = responseService.updateAnswer(sessionId, response.id(), vague.id(),
                new AnswerUpdateRequest(vague.state(), vague.answerText(), "The answer is still vague.",
                        true, "REJECT", "The answer does not define a style."));
        ResponseAnswer rejectedAnswer = answer(rejected.get(0), vagueQ);
        assertThat(rejectedAnswer.decisionState()).isEqualTo(ResponseAnswer.REJECTED);
        assertThat(rejectedAnswer.decisionReason()).isEqualTo("The answer does not define a style.");
        assertThat(rejectedAnswer.appliedRequirementId()).isNull();
        int eventsAfterReject = state().events().size();
        int versionsAfterReject = state().scopeVersions().size();
        // Repeating the same decision returns the stored result without duplicate events or versions.
        List<ClientResponse> repeatedReject = responseService.updateAnswer(sessionId, response.id(), vague.id(),
                new AnswerUpdateRequest(vague.state(), vague.answerText(), "The answer is still vague.",
                        true, "REJECT", "The answer does not define a style."));
        assertThat(answer(repeatedReject.get(0), vagueQ).decisionState()).isEqualTo(ResponseAnswer.REJECTED);
        assertThat(state().events()).hasSize(eventsAfterReject);
        assertThat(state().scopeVersions()).hasSize(versionsAfterReject);
        // A rejected decision is final.
        assertApi(() -> responseService.updateAnswer(sessionId, response.id(), vague.id(),
                        new AnswerUpdateRequest(vague.state(), vague.answerText(), "Try again.",
                                true, "APPROVE", null)),
                HttpStatus.CONFLICT, "INVALID_TRANSITION");

        // Request clarification records the reason and creates one unapproved follow-up with lineage.
        List<ClientResponse> clarification = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), date.interpretation(),
                        true, "REQUEST_CLARIFICATION", "Confirm the exact launch date."));
        ResponseAnswer clarified = answer(clarification.get(0), dateQ);
        assertThat(clarified.decisionState()).isEqualTo(ResponseAnswer.CLARIFICATION_REQUESTED);
        assertThat(clarified.decisionReason()).isEqualTo("Confirm the exact launch date.");
        assertThat(clarified.appliedRequirementId()).isNull();
        ClarificationQuestion followUp = state().analysis().questions().stream()
                .filter(q -> q.id().equals("q-followup-" + date.id())).findFirst().orElseThrow();
        assertThat(followUp.parentQuestionId()).isEqualTo(dateQ);
        assertThat(followUp.approved()).isFalse();
        assertThat(followUp.lifecycleState()).isEqualTo(ClarificationQuestion.DRAFT);
        int questionCount = state().analysis().questions().size();
        int eventsAfterClarify = state().events().size();
        List<ClientResponse> repeatedClarify = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), date.interpretation(),
                        true, "REQUEST_CLARIFICATION", "Confirm the exact launch date."));
        assertThat(answer(repeatedClarify.get(0), dateQ).decisionState())
                .isEqualTo(ResponseAnswer.CLARIFICATION_REQUESTED);
        assertThat(state().analysis().questions()).hasSize(questionCount);
        assertThat(state().events()).hasSize(eventsAfterClarify);

        // Approving applies the answer once and creates one new version.
        List<ClientResponse> approved = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                        true, "APPROVE", null));
        ResponseAnswer approvedAnswer = answer(approved.get(0), dateQ);
        assertThat(approvedAnswer.decisionState()).isEqualTo(ResponseAnswer.APPROVED);
        assertThat(approvedAnswer.appliedRequirementId()).isNotBlank();
        String appliedId = approvedAnswer.appliedRequirementId();
        assertThat(state().analysis().requirements()).anyMatch(r -> r.id().equals(appliedId)
                && r.text().equals("Launch on 15 March 2027."));
        int eventsAfterApprove = state().events().size();
        int versionsAfterApprove = state().scopeVersions().size();
        assertThat(versionsAfterApprove).isGreaterThanOrEqualTo(2);
        ScopeVersion latest = state().scopeVersions().get(versionsAfterApprove - 1);
        assertThat(latest.hashValid()).isTrue();
        assertThat(latest.snapshotHash()).hasSize(64);
        List<ClientResponse> repeatedApprove = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                        true, "APPROVE", null));
        assertThat(answer(repeatedApprove.get(0), dateQ).decisionState()).isEqualTo(ResponseAnswer.APPROVED);
        assertThat(state().events()).hasSize(eventsAfterApprove);
        assertThat(state().scopeVersions()).hasSize(versionsAfterApprove);

        // Settling requires a reason and makes the decision final and the question settled.
        assertValidation(() -> responseService.updateAnswer(sessionId, response.id(), date.id(),
                        new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                                true, "SETTLE", "")), "reason", "reason");
        List<ClientResponse> settled = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                        true, "SETTLE", "Client confirmed the date in writing."));
        ResponseAnswer settledAnswer = answer(settled.get(0), dateQ);
        assertThat(settledAnswer.decisionState()).isEqualTo(ResponseAnswer.SETTLED);
        assertThat(settledAnswer.decisionReason()).isEqualTo("Client confirmed the date in writing.");
        assertThat(settledAnswer.appliedRequirementId()).isEqualTo(appliedId);
        assertThat(state().analysis().questions().stream().filter(q -> q.id().equals(dateQ)).findFirst().orElseThrow()
                .lifecycleState()).isEqualTo(ClarificationQuestion.SETTLED);
        assertThat(state().events()).anyMatch(e -> e.type().equals(com.scopesignal.model.ScopeEvent.ANSWER_DECISION)
                && e.description().contains("Client confirmed the date in writing."));
        int finalEvents = state().events().size();
        List<ClientResponse> repeatedSettle = responseService.updateAnswer(sessionId, response.id(), date.id(),
                new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                        true, "SETTLE", "Client confirmed the date in writing."));
        assertThat(answer(repeatedSettle.get(0), dateQ).decisionState()).isEqualTo(ResponseAnswer.SETTLED);
        assertThat(state().events()).hasSize(finalEvents);
        assertApi(() -> responseService.updateAnswer(sessionId, response.id(), date.id(),
                        new AnswerUpdateRequest(date.state(), date.answerText(), "Launch on 15 March 2027.",
                                true, "REJECT", "Changed my mind")),
                HttpStatus.CONFLICT, "INVALID_TRANSITION");
    }

    @Test
    void laterRoundDetectsChangedClientDecisionAgainstPreviousRound() {
        String dateQ = questionIdByText("target delivery date");
        responseService.addResponse(sessionId, "The launch date is 15 March 2027.",
                List.of(new ResponseAnswerInput(dateQ, "The launch date is 15 March 2027.")));
        List<ClientResponse> second = responseService.addResponse(sessionId, "The launch date is 20 April 2027.",
                List.of(new ResponseAnswerInput(dateQ, "The launch date is 20 April 2027.")));
        assertThat(second).hasSize(2);
        ResponseAnswer changed = answer(second.get(1), dateQ);
        assertThat(changed.state()).isEqualTo(ResponseAnswerState.CONFLICTING);
        assertThat(changed.note()).contains("changed an earlier date");
        assertThat(changed.answerText()).isEqualTo("The launch date is 20 April 2027.");
    }

    private static ClarificationQuestion question(String id, String text, List<String> options,
                                                  com.scopesignal.model.AnswerType type,
                                                  List<String> related) {
        return new ClarificationQuestion(id, text, "Internal reason for " + id,
                com.scopesignal.model.Priority.HIGH, "Because the scope needs it.", type == null
                        ? com.scopesignal.model.AnswerType.FREE_TEXT : type,
                options, true, true, related, true, "RULE", 0);
    }

    private static Requirement requirement(String id, String text, RequirementCategory category) {
        return new Requirement(id, category, text, RequirementStatus.CONFIRMED,
                new Evidence(text, SourceType.ORIGINAL_REQUEST, "original-request", true, "Checked"),
                ReviewState.ACCEPTED, "", null, List.of());
    }

    private static void assertApi(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                  HttpStatus status, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
        });
    }

    private static void assertValidation(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                         String message, String field) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(e.getMessage()).contains(message);
            assertThat(e.fields()).containsKey(field);
        });
    }
}
