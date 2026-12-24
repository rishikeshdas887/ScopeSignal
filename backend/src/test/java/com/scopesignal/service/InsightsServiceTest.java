package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.FeedbackSubmitRequest;
import com.scopesignal.web.dto.SatisfactionSummary;
import com.scopesignal.web.dto.SessionInsights;
import com.scopesignal.web.dto.RequirementUpdateRequest;

class InsightsServiceTest {

    private SessionStore store;
    private SessionRepository repo;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private RequirementService requirementService;
    private ResponseService responseService;
    private BriefService briefService;
    private InvitationService invitationService;
    private ClientPortalService portalService;
    private FeedbackService feedbackService;
    private InsightsService insightsService;
    private String sessionId;

    @BeforeEach
    void setUp() {
        store = new SessionStore();
        repo = store.repository();
        analysisService = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
        questionService = new QuestionService(store);
        requirementService = new RequirementService(store);
        responseService = new ResponseService(store, new ResponseReconciler());
        briefService = new BriefService(store);
        invitationService = new InvitationService(store, repo);
        portalService = new ClientPortalService(store, repo, responseService, briefService);
        feedbackService = new FeedbackService(portalService, repo, "moderation-key");
        insightsService = new InsightsService(store, feedbackService, 5);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questionService.approveAll(sessionId);
    }

    private void submitOneFeedback(int clarity, int usefulness, int accuracy, int overall,
                                   String comment, boolean consent) {
        CreatedInvitation created = invitationService.create(sessionId, 7);
        String qid = store.get(sessionId).orElseThrow().analysis().questions().get(0).id();
        portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput(qid, "The launch date is 15 March 2027."))));
        invitationService.requestFeedback(sessionId, created.invitation().id());
        feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(clarity, usefulness, accuracy, overall, comment, consent));
    }

    @Test
    void publicStatisticsStayHiddenBelowThresholdAndAggregateAboveIt() {
        for (int i = 0; i < 4; i++) {
            submitOneFeedback(5, 4, 5, 4, "", false);
        }
        SatisfactionSummary hidden = insightsService.satisfaction();
        assertThat(hidden.sufficient()).isFalse();
        assertThat(hidden.submissionCount()).isEqualTo(4);
        assertThat(hidden.threshold()).isEqualTo(5);
        assertThat(hidden.message()).contains("Client insights are being collected");
        assertThat(hidden.overallAverage()).isNull();
        assertThat(hidden.averages()).isEmpty();
        assertThat(hidden.comments()).isEmpty();
        assertThat(hidden.reviews()).isEmpty();

        submitOneFeedback(4, 5, 3, 5, "Very helpful. Call me on 98765 43210 or a@b.com", true);
        // A consented review appears at once (anonymised); aggregate comments still need moderation.
        SatisfactionSummary early = insightsService.satisfaction();
        assertThat(early.sufficient()).isTrue();
        assertThat(early.reviews()).hasSize(1);
        assertThat(early.reviews().get(0).comment()).doesNotContain("98765").doesNotContain("a@b.com");
        assertThat(early.comments()).isEmpty();
        SatisfactionSummary shown = insightsService.satisfaction();
        assertThat(shown.sufficient()).isTrue();
        assertThat(shown.submissionCount()).isEqualTo(5);
        assertThat(shown.overallAverage()).isEqualTo(4.2);
        assertThat(shown.averages()).containsEntry("clarity", 4.8).containsEntry("usefulness", 4.2)
                .containsEntry("accuracy", 4.6).containsEntry("overall", 4.2);
        assertThat(shown.label()).isEqualTo("Based on 5 anonymous feedback submissions.");
        assertThat(shown.distribution().values().stream().mapToLong(Long::longValue).sum()).isEqualTo(5);
        assertThat(shown.trend()).hasSize(1);
        assertThat(shown.trend().get(0).count()).isEqualTo(5);
        // Comment needs moderation even with consent.
        assertThat(shown.comments()).isEmpty();

        String feedbackId = repo.listFeedback().stream()
                .filter(f -> f.comment() != null).findFirst().orElseThrow().id();
        feedbackService.moderate(feedbackId, "moderation-key", true);
        SatisfactionSummary withComment = insightsService.satisfaction();
        assertThat(withComment.comments()).hasSize(1);
        assertThat(withComment.comments().get(0)).doesNotContain("98765").doesNotContain("a@b.com");
        assertThat(withComment.reviews()).hasSize(1);
        assertThat(withComment.reviews().get(0).comment()).doesNotContain("98765").doesNotContain("a@b.com");
        // Public summary shape has no ids.
        assertThat(SatisfactionSummary.class.getRecordComponents())
                .noneMatch(c -> c.getName().toLowerCase().contains("id"));
        assertThat(com.scopesignal.web.dto.ReviewSummary.class.getRecordComponents())
                .noneMatch(c -> c.getName().toLowerCase().contains("id"));
    }

    @Test
    void reviewsAppearBelowThresholdOnlyWhenClientsConsent() {
        submitOneFeedback(5, 5, 5, 5, "Clear and useful scope.", true);
        submitOneFeedback(4, 4, 4, 4, "Private note with no consent.", false);

        SatisfactionSummary summary = insightsService.satisfaction();
        assertThat(summary.sufficient()).isFalse();
        assertThat(summary.reviews()).hasSize(1);
        assertThat(summary.reviews().get(0).comment()).isEqualTo("Clear and useful scope.");
        assertThat(summary.comments()).isEmpty();
    }

    @Test
    void clarityRateCountsOnlyFullyAnsweredApprovedQuestions() {
        List<ClarificationQuestion> questions = store.get(sessionId).orElseThrow().analysis().questions();
        String qid = questions.get(0).id();
        CreatedInvitation created = invitationService.create(sessionId, 7);
        portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput(qid, "The launch date is 15 March 2027."))));

        SessionInsights insights = insightsService.sessionInsights(sessionId);
        assertThat(insights.totalApprovedQuestions()).isEqualTo(questions.size());
        assertThat(insights.fullyAnswered()).isEqualTo(1);
        assertThat(insights.unanswered()).isEqualTo(questions.size() - 1);
        double expected = Math.round(1000.0 / questions.size()) / 10.0;
        assertThat(insights.resolutionRate()).isEqualTo(expected);
        assertThat(insights.label()).contains("Resolution rate");
        assertThat(insights.remainingDecisions()).isNotEmpty();
        assertThat(insights.timeline()).anyMatch(e -> e.type().equals("ORIGINAL_SCOPE"));
        assertThat(insights.timeline()).anyMatch(e -> e.type().equals("CLIENT_RESPONSE"));

        // No questions approved => 0% and an honest message.
        StoreOnly();
    }

    private void StoreOnly() {
        String emptySession = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        SessionInsights empty = insightsService.sessionInsights(emptySession);
        assertThat(empty.totalApprovedQuestions()).isZero();
        assertThat(empty.resolutionRate()).isZero();
        assertThat(empty.label()).contains("Approve questions");
    }

    @Test
    void ledgerRecordsEditsAndReconstructsComparableVersions() {
        SessionState session = store.get(sessionId).orElseThrow();
        String reqId = session.analysis().requirements().get(0).id();
        String originalText = session.analysis().requirements().get(0).text();

        requirementService.update(sessionId, reqId, new RequirementUpdateRequest(
                originalText + " (edited)", session.analysis().requirements().get(0).status(), null));

        SessionInsights insights = insightsService.sessionInsights(sessionId);
        assertThat(insights.timeline()).anyMatch(e -> e.type().equals("REQUIREMENT_MODIFIED")
                && reqId.equals(e.requirementId()) && originalText.equals(e.previousValue())
                && e.newValue().contains("(edited)"));
        assertThat(insights.versions().size()).isGreaterThanOrEqualTo(2);
        assertThat(insights.versions().get(0).label()).isEqualTo("Original scope");
        assertThat(insights.versions().get(0).items())
                .anyMatch(i -> i.id().equals(reqId) && i.text().equals(originalText));
        assertThat(insights.versions().get(insights.versions().size() - 1).items())
                .anyMatch(i -> i.id().equals(reqId) && i.text().contains("(edited)"));
    }
}
