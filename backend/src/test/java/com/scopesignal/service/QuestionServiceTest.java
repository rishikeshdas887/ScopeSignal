package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Priority;
import com.scopesignal.model.SessionView;
import com.scopesignal.web.dto.QuestionInput;

class QuestionServiceTest {

    private SessionStore store;
    private QuestionService questionService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        AnalysisService analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        SessionView view = analysisService.analyze(AnalysisServiceTest.SAMPLE).session();
        sessionId = view.sessionId();
        questionService = new QuestionService(store);
    }

    private QuestionInput input(String id, String text, int order, boolean approved) {
        return new QuestionInput(id, text, "Because scope needs it.", Priority.HIGH, "It blocks planning.",
                AnswerType.FREE_TEXT, List.of(), false, true, List.of("req-1", "unknown-id"), approved, "AI", order);
    }

    @Test
    void replacesQuestionsKeepsFreelancerEditsAndNormalisesOrder() {
        List<ClarificationQuestion> saved = questionService.replaceQuestions(sessionId, List.of(
                input("q-custom", "Edited question text?", 5, true),
                input("q-1", "First question text?", 1, false)));

        assertThat(saved).hasSize(2);
        assertThat(saved.get(0).id()).isEqualTo("q-1");
        assertThat(saved.get(0).order()).isZero();
        assertThat(saved.get(0).approved()).isFalse();
        assertThat(saved.get(1).id()).isEqualTo("q-custom");
        assertThat(saved.get(1).order()).isEqualTo(1);
        assertThat(saved.get(1).text()).isEqualTo("Edited question text?");
        assertThat(saved.get(1).approved()).isTrue();
        assertThat(saved.get(1).relatedRequirementIds()).containsExactly("req-1");

        SessionView view = store.get(sessionId).map(s -> new SessionView(
                s.id(), s.createdAt(), s.updatedAt(), s.originalRequest(), s.analysis(), s.responses())).orElseThrow();
        assertThat(view.originalRequest()).isEqualTo(AnalysisServiceTest.SAMPLE);
        assertThat(view.analysis().questions()).hasSize(2);
        assertThat(view.analysis().requirements()).isNotEmpty();
    }

    @Test
    void rejectsBlankQuestionText() {
        assertValidation(() -> questionService.replaceQuestions(sessionId,
                List.of(input("q-1", "   ", 0, false))), "question text");
    }

    @Test
    void rejectsChoiceQuestionWithoutOptionsOrOther() {
        QuestionInput bad = new QuestionInput("q-1", "Which pages do you need?", "Pages matter.",
                Priority.HIGH, "Blocks scope.", AnswerType.SINGLE_CHOICE, List.of(), false, true,
                List.of(), false, "CUSTOM", 0);

        assertValidation(() -> questionService.replaceQuestions(sessionId, List.of(bad)), "at least one option");
    }

    @Test
    void choiceQuestionWithOtherIsAcceptedAndNonChoiceClearsOptions() {
        QuestionInput withOther = new QuestionInput("q-1", "Which pages do you need?", "Pages matter.",
                Priority.HIGH, "Blocks scope.", AnswerType.SINGLE_CHOICE, List.of(), true, true,
                List.of(), false, "CUSTOM", 0);
        QuestionInput nonChoice = new QuestionInput("q-2", "What is the deadline?", "Date matters.",
                Priority.HIGH, "Blocks planning.", AnswerType.DATE, List.of("ignored"), false, true,
                List.of(), false, "CUSTOM", 1);

        List<ClarificationQuestion> saved = questionService.replaceQuestions(sessionId, List.of(withOther, nonChoice));

        assertThat(saved.get(0).allowOther()).isTrue();
        assertThat(saved.get(1).options()).isEmpty();
        assertThat(saved.get(1).allowOther()).isFalse();
    }

    @Test
    void rejectsMissingQuestionsList() {
        assertValidation(() -> questionService.replaceQuestions(sessionId, null), "questions list");
    }

    @Test
    void approveAllMarksEveryQuestionApproved() {
        List<ClarificationQuestion> saved = questionService.replaceQuestions(sessionId, List.of(
                input("q-1", "First question text?", 0, false),
                input("q-2", "Second question text?", 1, false)));

        List<ClarificationQuestion> approved = questionService.approveAll(sessionId);

        assertThat(approved).hasSize(2);
        assertThat(approved).allMatch(ClarificationQuestion::approved);
        assertThat(approved).extracting(ClarificationQuestion::id).containsExactly("q-1", "q-2");
        assertThat(approved).hasSize(saved.size());
    }

    @Test
    void approvingQuestionsClearsTheCachedBriefSoHistoryIsCurrent() {
        BriefService briefService = new BriefService(store);
        assertThat(briefService.getBrief(sessionId).clarificationHistory())
                .allMatch(h -> h.state().equals("DRAFT"));

        questionService.approveAll(sessionId);

        assertThat(briefService.getBrief(sessionId).clarificationHistory())
                .isNotEmpty()
                .allMatch(h -> h.state().equals("UNANSWERED"));
    }

    @Test
    void unknownSessionIsNotFound() {
        assertThatThrownBy(() -> questionService.replaceQuestions("missing", List.of()))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> questionService.approveAll("missing"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private void assertValidation(Runnable action, String expectedPart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.code()).isEqualTo("VALIDATION_FAILED");
                    assertThat(api.getMessage()).contains(expectedPart);
                });
    }
}
