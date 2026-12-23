package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ChecklistItem;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SourceType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseAnswerInput;

class ResponseServiceTest {

    private static final String NUMBERED_RESPONSE = String.join("\n",
            "Here are our answers:",
            "",
            "1. The launch date is 15 March 2027.",
            "2. Home, About, Services, Portfolio and Contact.",
            "3. 15 March 2027.",
            "4. A booking form and a contact form.",
            "5. Minimal and typography-led",
            "6. It should feel trustworthy and formal.",
            "7. We want a clean, modern look.",
            "8. No, we do not have a reference yet.",
            "9. The site must be approved by our director.",
            "10. The developer will design and build the whole site.");

    private SessionStore store;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private ResponseService responseService;
    private BriefService briefService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        questionService = new QuestionService(store);
        responseService = new ResponseService(store, new ResponseReconciler());
        briefService = new BriefService(store);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
    }

    private void approveAll() {
        questionService.approveAll(sessionId);
    }

    private List<Requirement> requirements() {
        return store.get(sessionId).orElseThrow().analysis().requirements();
    }

    @Test
    void recordsResponseOnlyAfterQuestionsAreApproved() {
        assertValidation(() -> responseService.addResponse(sessionId, "1. 15 March 2027"),
                "Approve at least one question", "questions");

        approveAll();
        List<ClientResponse> responses = responseService.addResponse(sessionId, "1. 15 March 2027");

        assertThat(responses).hasSize(1);
        ClientResponse response = responses.get(0);
        assertThat(response.id()).isEqualTo("resp-1");
        assertThat(response.round()).isEqualTo(1);
        assertThat(response.engine()).isEqualTo(ResponseReconciler.ENGINE);
        assertThat(response.rawText()).isEqualTo("1. 15 March 2027");
        assertThat(response.receivedAt()).isNotBlank();
        assertThat(response.answers()).hasSize(10);
        assertThat(response.answers().get(0).questionText()).isEqualTo("What is the target delivery date?");
        assertThat(response.answers().get(0).state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(response.answers().get(0).answerText()).isEqualTo("15 March 2027");
        assertThat(response.answers().get(1).state()).isEqualTo(ResponseAnswerState.UNANSWERED);
        assertThat(analysisService.get(sessionId).responses()).hasSize(1);
    }

    @Test
    void reconcilesNumberedResponseAndKeepsExactClientText() {
        approveAll();

        ClientResponse response = responseService.addResponse(sessionId, NUMBERED_RESPONSE).get(0);
        Map<String, ResponseAnswer> byQuestion = response.answers().stream()
                .collect(Collectors.toMap(ResponseAnswer::questionText, Function.identity()));

        assertThat(response.answers()).allSatisfy(a ->
                assertThat(a.suggestedState()).isEqualTo(a.state()));
        ResponseAnswer date = byQuestion.get("What is the target delivery date?");
        assertThat(date.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(date.answerText()).isEqualTo("The launch date is 15 March 2027.");

        ResponseAnswer pages = byQuestion.get("What are the names of the pages?");
        assertThat(pages.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(pages.relatedRequirementIds()).containsExactly("req-1");

        ResponseAnswer features = byQuestion.get("Which features must the project include?");
        assertThat(features.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);

        ResponseAnswer modern = byQuestion.get("What does 'modern' mean for this project?");
        assertThat(modern.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(modern.answerText()).isEqualTo("Minimal and typography-led");
        assertThat(modern.note()).contains("matches the option");
        assertThat(modern.relatedRequirementIds()).containsExactly("req-3");

        ResponseAnswer professional = byQuestion.get("What does 'professional' mean for this project?");
        assertThat(professional.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);

        ResponseAnswer attractive = byQuestion.get("What does 'attractive' mean for this project?");
        assertThat(attractive.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(attractive.note()).contains("modern").contains("clean");

        assertThat(response.answers()).filteredOn(a -> !a.answerText().isEmpty())
                .allSatisfy(a -> assertThat(NUMBERED_RESPONSE).contains(a.answerText()));
    }

    @Test
    void rejectsBlankTooLongAndControlCharacterResponses() {
        approveAll();
        assertValidation(() -> responseService.addResponse(sessionId, "   "),
                "Paste the client response", "responseText");
        assertValidation(() -> responseService.addResponse(sessionId, "a".repeat(20001)),
                "too long", "responseText");
        assertValidation(() -> responseService.addResponse(sessionId, "The deadline is soon.\u0000"),
                "control characters", "responseText");
    }

    @Test
    void secondRoundIsAppendedAndBriefHistoryIncludesBothRounds() {
        approveAll();
        briefService.getBrief(sessionId);

        responseService.addResponse(sessionId, NUMBERED_RESPONSE);
        List<ClientResponse> responses = responseService.addResponse(sessionId, "1. 20 April 2027");

        assertThat(responses).extracting(ClientResponse::id).containsExactly("resp-1", "resp-2");
        assertThat(responses).extracting(ClientResponse::round).containsExactly(1, 2);
        assertThat(responses.get(1).answers().get(0).answerText()).isEqualTo("20 April 2027");
        // The cached brief is cleared so it rebuilds with the new history.
        assertThat(store.get(sessionId).orElseThrow().brief()).isNull();

        ScopeBrief brief = briefService.getBrief(sessionId);
        int questionCount = store.get(sessionId).orElseThrow().analysis().questions().size();
        assertThat(brief.clarificationHistory()).hasSize(questionCount * 3);
        assertThat(brief.clarificationHistory()).filteredOn(h -> h.round().equals("2")).hasSize(questionCount);
        assertThat(brief.clarificationHistory()).filteredOn(h -> h.round().equals("3")).hasSize(questionCount);
        assertThat(brief.clarificationHistory()).anySatisfy(h -> {
            assertThat(h.round()).isEqualTo("2");
            assertThat(h.source()).isEqualTo("Client response");
            assertThat(h.question()).isEqualTo("What is the target delivery date?");
            assertThat(h.answer()).isEqualTo("The launch date is 15 March 2027.");
            assertThat(h.state()).isEqualTo("ANSWERED");
            assertThat(h.note()).startsWith("Client answered:");
        });
        assertThat(brief.clarificationHistory())
                .filteredOn(h -> h.round().equals("3") && h.state().equals("UNANSWERED"))
                .hasSize(questionCount - 1);
    }

    @Test
    void reviewedFullyAnsweredAnswerEntersConfirmedScopeAndResolvesDeadline() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);

        List<ClientResponse> updated = responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "the launch date is 15 march 2027.", "  Launch deadline: 15 March 2027.  ", true));
        ResponseAnswer answer = updated.get(0).answers().get(0);

        assertThat(answer.appliedRequirementId()).isEqualTo("req-10");
        assertThat(answer.interpretation()).isEqualTo("Launch deadline: 15 March 2027.");
        assertThat(answer.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        // Exact source text is restored, even when the freelancer typed a different case.
        assertThat(answer.answerText()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(answer.note()).isEqualTo("The answer gives a date or time frame.");

        Requirement added = requirements().stream()
                .filter(r -> r.id().equals("req-10")).findFirst().orElseThrow();
        assertThat(added.category()).isEqualTo(RequirementCategory.DATE_MILESTONE);
        assertThat(added.status()).isEqualTo(RequirementStatus.CONFIRMED);
        assertThat(added.reviewState()).isEqualTo(ReviewState.EDITED_BY_FREELANCER);
        assertThat(added.text()).isEqualTo("Launch deadline: 15 March 2027.");
        assertThat(added.evidence().sourceType()).isEqualTo(SourceType.CLIENT_RESPONSE);
        assertThat(added.evidence().sourceId()).isEqualTo("response-1");
        assertThat(added.evidence().verified()).isTrue();
        assertThat(added.evidence().quote()).isEqualTo("The launch date is 15 March 2027.");

        ScopeBrief brief = briefService.getBrief(sessionId);
        assertThat(brief.datesAndMilestones()).containsExactly("Launch deadline: 15 March 2027.");
        assertThat(brief.toBeConfirmed())
                .doesNotContain("Deadline: To be confirmed")
                .contains("Pages: To be confirmed");
        assertThat(brief.unresolvedDecisions())
                .noneMatch(t -> t.contains("delivery deadline is not specified"))
                .anyMatch(t -> t.contains("names of the pages"));
        assertThat(brief.clarificationHistory())
                .filteredOn(h -> h.round().equals("2") && h.question().equals("What is the target delivery date?"))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.state()).isEqualTo("ANSWERED");
                    assertThat(h.note()).isEqualTo("Launch deadline: 15 March 2027.");
                });
    }

    @Test
    void reviewedPageAnswerEntersDeliverablesChecklistAndResolvesPagesTopic() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);

        responseService.updateAnswer(sessionId, "resp-1", "a-1-2",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "Home, About, Services, Portfolio and Contact.",
                        "Pages: Home, About, Services, Portfolio and Contact.", true));

        Requirement added = requirements().stream()
                .filter(r -> r.id().equals("req-10")).findFirst().orElseThrow();
        assertThat(added.category()).isEqualTo(RequirementCategory.PAGE_COMPONENT);

        ScopeBrief brief = briefService.getBrief(sessionId);
        assertThat(brief.deliverables())
                .contains("The website must contain five pages.", "Pages: Home, About, Services, Portfolio and Contact.");
        assertThat(brief.confirmedChecklist()).extracting(ChecklistItem::label)
                .contains("Pages: Home, About, Services, Portfolio and Contact.");
        assertThat(brief.toBeConfirmed())
                .doesNotContain("Pages: To be confirmed")
                .contains("Deadline: To be confirmed");
    }

    @Test
    void resavedAnswerUpdatesSameRequirementAndCanBeRemovedFromScope() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);
        responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Launch deadline: 15 March 2027.", true));
        int countAfterApply = requirements().size();

        List<ClientResponse> updated = responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Final launch deadline: 15 March 2027.", true));
        assertThat(updated.get(0).answers().get(0).appliedRequirementId()).isEqualTo("req-10");
        assertThat(requirements()).hasSize(countAfterApply);
        assertThat(requirements()).anySatisfy(r -> {
            assertThat(r.id()).isEqualTo("req-10");
            assertThat(r.text()).isEqualTo("Final launch deadline: 15 March 2027.");
        });

        List<ClientResponse> removed = responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Final launch deadline: 15 March 2027.", false));
        assertThat(removed.get(0).answers().get(0).appliedRequirementId()).isNull();
        assertThat(requirements()).hasSize(countAfterApply - 1)
                .noneMatch(r -> r.id().equals("req-10"));
        ScopeBrief brief = briefService.getBrief(sessionId);
        assertThat(brief.datesAndMilestones()).isEmpty();
        assertThat(brief.toBeConfirmed()).contains("Deadline: To be confirmed");
    }

    @Test
    void overrideToPartialKeepsTheAnswerOpenInTheBrief() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);

        List<ClientResponse> updated = responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.PARTIALLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Launch deadline: around 15 March 2027.", true));
        ResponseAnswer answer = updated.get(0).answers().get(0);
        assertThat(answer.state()).isEqualTo(ResponseAnswerState.PARTIALLY_ANSWERED);
        assertThat(answer.suggestedState()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(answer.note()).isEqualTo("State set by the freelancer during review.");

        Requirement added = requirements().stream()
                .filter(r -> r.id().equals("req-10")).findFirst().orElseThrow();
        assertThat(added.status()).isEqualTo(RequirementStatus.UNCLEAR);

        ScopeBrief brief = briefService.getBrief(sessionId);
        assertThat(brief.datesAndMilestones()).isEmpty();
        assertThat(brief.unresolvedDecisions()).contains("Launch deadline: around 15 March 2027.");
        assertThat(brief.toBeConfirmed()).contains("Deadline: To be confirmed");
    }

    @Test
    void draftsUnapprovedFollowUpQuestionForUnsettledAnswerAndRemovesItWhenSettled() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);
        int baseQuestions = store.get(sessionId).orElseThrow().analysis().questions().size();

        responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.PARTIALLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Launch is around March 2027.", true));
        List<ClarificationQuestion> questions = store.get(sessionId).orElseThrow().analysis().questions();
        assertThat(questions).hasSize(baseQuestions + 1);
        ClarificationQuestion followUp = questions.stream()
                .filter(q -> q.id().equals("q-followup-a-1-1")).findFirst().orElseThrow();
        assertThat(followUp.approved()).isFalse();
        assertThat(followUp.origin()).isEqualTo("FOLLOW_UP");
        assertThat(followUp.text()).contains("What is the target delivery date?");
        assertThat(followUp.priorityReason()).isNotBlank();
        assertThat(followUp.relatedRequirementIds()).contains("req-10");

        // Saving the same open review again does not duplicate the draft.
        responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.PARTIALLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Launch is around March 2027.", true));
        assertThat(store.get(sessionId).orElseThrow().analysis().questions()).hasSize(baseQuestions + 1);

        // A later fully answered review removes the unapproved follow-up draft.
        responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                        "The launch date is 15 March 2027.", "Launch deadline: 15 March 2027.", true));
        assertThat(store.get(sessionId).orElseThrow().analysis().questions()).hasSize(baseQuestions);
    }

    @Test
    void explicitAnswersMapByQuestionIdAndAvoidGuessing() {
        approveAll();
        List<ClarificationQuestion> questions = store.get(sessionId).orElseThrow().analysis().questions();
        String dateQuestionId = questions.get(0).id();
        String raw = "Hi, here are our answers.\n\nThe launch date is 15 March 2027.\n\nWe will discuss the rest later.";

        // Plain paragraphs without numbering are rejected, not mapped by position.
        assertValidation(() -> responseService.addResponse(sessionId, raw),
                "Could not match the answers to the questions with confidence", "responseText");

        List<ClientResponse> responses = responseService.addResponse(sessionId, raw,
                List.of(new ResponseAnswerInput(dateQuestionId, "The launch date is 15 March 2027.")));
        ResponseAnswer mapped = responses.get(0).answers().get(0);
        assertThat(mapped.questionId()).isEqualTo(dateQuestionId);
        assertThat(mapped.answerText()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(mapped.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(responses.get(0).answers()).filteredOn(a -> !a.questionId().equals(dateQuestionId))
                .allSatisfy(a -> {
                    assertThat(a.state()).isEqualTo(ResponseAnswerState.UNANSWERED);
                    assertThat(a.answerText()).isEmpty();
                });
    }

    @Test
    void explicitAnswerMappingRejectsUnknownDuplicateAndInventedText() {
        approveAll();
        String q1 = store.get(sessionId).orElseThrow().analysis().questions().get(0).id();
        String raw = "The launch date is 15 March 2027.";

        assertValidation(() -> responseService.addResponse(sessionId, raw,
                        List.of(new ResponseAnswerInput("q-unknown", raw))),
                "not approved", "answers");
        assertValidation(() -> responseService.addResponse(sessionId, raw,
                        List.of(new ResponseAnswerInput(q1, raw), new ResponseAnswerInput(q1, raw))),
                "only one answer", "answers");
        assertValidation(() -> responseService.addResponse(sessionId, raw,
                        List.of(new ResponseAnswerInput(q1, "Text the client never wrote."))),
                "must be copied from the client response text", "answers");
        assertThat(store.get(sessionId).orElseThrow().responses()).isEmpty();
    }

    @Test
    void reviewValidationAndNotFound() {
        approveAll();
        responseService.addResponse(sessionId, NUMBERED_RESPONSE);

        assertValidation(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                        new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                                "Text that is not in the response.", "Launch deadline: 15 March 2027.", true)),
                "must be copied from the client response", "answerText");
        assertValidation(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                        new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED,
                                "The launch date is 15 March 2027.", "   ", true)),
                "Add a short interpretation", "interpretation");
        assertValidation(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                        new AnswerUpdateRequest(ResponseAnswerState.UNANSWERED, "", "No answer yet, still open.", true)),
                "cannot be added to the scope brief", "applyToScope");
        assertValidation(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-1",
                        new AnswerUpdateRequest(null, "The launch date is 15 March 2027.", "Launch deadline.", false)),
                "Choose an answer state", "state");
        assertValidation(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-1", null),
                "Send the reviewed answer fields", "answer");

        assertNotFound(() -> responseService.updateAnswer(sessionId, "resp-99", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED, "x", "Valid interpretation.", false)));
        assertNotFound(() -> responseService.updateAnswer(sessionId, "resp-1", "a-1-99",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED, "x", "Valid interpretation.", false)));
        assertNotFound(() -> responseService.addResponse("missing", NUMBERED_RESPONSE));
        assertNotFound(() -> responseService.updateAnswer("missing", "resp-1", "a-1-1",
                new AnswerUpdateRequest(ResponseAnswerState.FULLY_ANSWERED, "x", "Valid interpretation.", false)));
    }

    private void assertValidation(Runnable action, String messagePart, String field) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.code()).isEqualTo("VALIDATION_FAILED");
                    assertThat(api.getMessage()).contains(messagePart);
                    assertThat(api.fields()).containsKey(field);
                });
    }

    private void assertNotFound(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(api.code()).isEqualTo("NOT_FOUND");
                });
    }
}
