package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.FeedbackSubmitRequest;
import com.scopesignal.web.dto.InvitationView;

class InvitationPortalTest {

    private SessionStore store;
    private SessionRepository repo;
    private AnalysisService analysisService;
    private QuestionService questionService;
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
        responseService = new ResponseService(store, new ResponseReconciler());
        briefService = new BriefService(store);
        invitationService = new InvitationService(store, repo);
        portalService = new ClientPortalService(store, repo, responseService, briefService);
        feedbackService = new FeedbackService(portalService, repo, "moderation-key");
        insightsService = new InsightsService(store, feedbackService, 5);
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
    }

    private void approveAll() {
        questionService.approveAll(sessionId);
    }

    private CreatedInvitation invite() {
        return invitationService.create(sessionId, 7);
    }

    private String firstQuestionId() {
        return store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(ClarificationQuestion::approved).findFirst().orElseThrow().id();
    }

    private void respond(CreatedInvitation created) {
        portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput(firstQuestionId(), "The launch date is 15 March 2027."))));
    }

    @Test
    void invitationRequiresApprovedQuestionsAndStoresOnlyTokenHash() {
        assertValidation(() -> invitationService.create(sessionId, 7), "Approve at least one question", "questions");

        approveAll();
        CreatedInvitation created = invite();

        assertThat(created.token()).hasSizeGreaterThan(20);
        assertThat(created.invitation().status()).isEqualTo("ACTIVE");
        Invitation stored = repo.findInvitationById(created.invitation().id()).orElseThrow();
        assertThat(stored.tokenHash()).isEqualTo(SessionTokens.hashToken(created.token()));
        assertThat(stored.tokenHash()).isNotEqualTo(created.token());
        assertThat(invitationService.list(sessionId)).hasSize(1);
        assertThat(invitationService.list(sessionId).get(0).id()).isEqualTo(created.invitation().id());
    }

    @Test
    void portalShowsOnlyApprovedClientFacingQuestionsAndNoInternalData() {
        approveAll();
        // Keep only the first question approved.
        SessionState session = store.get(sessionId).orElseThrow();
        List<ClarificationQuestion> questions = session.analysis().questions();
        List<ClarificationQuestion> mixed = new java.util.ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            ClarificationQuestion q = questions.get(i);
            mixed.add(new ClarificationQuestion(q.id(), q.text(), q.reason(), q.priority(), q.priorityReason(),
                    q.answerType(), q.options(), q.allowOther(), q.allowNotDecided(), q.relatedRequirementIds(),
                    i == 0, q.origin(), q.order()));
        }
        store.put(session.withAnalysis(new com.scopesignal.model.AnalysisResult(
                session.analysis().summary(), session.analysis().requirements(),
                session.analysis().ambiguities(), session.analysis().missingDecisions(), mixed,
                session.analysis().model(), session.analysis().generatedAt()), Instant.now()));
        CreatedInvitation created = invite();

        ClientPortalView view = portalService.getPortal(created.token());

        assertThat(view.questions()).hasSize(1);
        assertThat(view.questions().get(0).id()).isEqualTo(questions.get(0).id());
        assertThat(view.brief()).isNull();
        assertThat(view.feedbackRequested()).isFalse();
        assertThat(view.projectTitle()).isEqualTo("Project scope clarification");
        // Client-facing question record has no internal reason or requirement ids.
        assertThat(ClientPortalView.class.getRecordComponents())
                .noneMatch(c -> c.getName().equals("originalRequest") || c.getName().equals("analysis"));
        assertThat(com.scopesignal.web.dto.ClientQuestion.class.getRecordComponents())
                .noneMatch(c -> c.getName().equals("reason") || c.getName().equals("relatedRequirementIds"));
    }

    @Test
    void rejectsInvalidExpiredAndRevokedInvitations() {
        approveAll();
        CreatedInvitation created = invite();

        assertApi(() -> portalService.getPortal("not-a-real-token-that-is-long-enough-000"),
                HttpStatus.NOT_FOUND, "NOT_FOUND");

        Invitation stored = repo.findInvitationById(created.invitation().id()).orElseThrow();
        Invitation expired = new Invitation(stored.id(), stored.sessionId(), stored.tokenHash(), stored.createdAt(),
                Instant.now().minus(1, ChronoUnit.HOURS), Invitation.ACTIVE, null, false, null, null);
        repo.saveInvitation(expired);
        assertApi(() -> portalService.getPortal(created.token()), HttpStatus.GONE, "INVITATION_EXPIRED");

        Invitation revoked = expired.withStatus(Invitation.REVOKED);
        repo.saveInvitation(revoked);
        assertApi(() -> portalService.getPortal(created.token()), HttpStatus.GONE, "INVITATION_REVOKED");
    }

    @Test
    void clientSubmissionFlowsIntoFreelancerWorkspaceAndOnlyOnce() {
        approveAll();
        CreatedInvitation created = invite();
        String questionId = firstQuestionId();

        // Unapproved or unknown question ids are rejected.
        assertValidation(() -> portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput("q-not-approved", "Some answer")))),
                "does not match an approved question", "answers");

        Map<String, String> ack = portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput(questionId, "The launch date is 15 March 2027."))));
        assertThat(ack.get("status")).isEqualTo("received");

        SessionState session = store.get(sessionId).orElseThrow();
        assertThat(session.responses()).hasSize(1);
        assertThat(session.responses().get(0).answers()).anyMatch(a ->
                a.questionId().equals(questionId) && a.answerText().equals("The launch date is 15 March 2027.")
                        && a.state().name().equals("FULLY_ANSWERED"));
        assertThat(repo.findInvitationById(created.invitation().id()).orElseThrow().effectiveStatus(Instant.now()))
                .isEqualTo("COMPLETED");

        assertApi(() -> portalService.submitResponse(created.token(), new ClientSubmissionRequest(
                List.of(new ClientAnswerInput(questionId, "Again")))),
                HttpStatus.CONFLICT, "INVITATION_COMPLETED");
        // The client view still opens after submission and shows the received state.
        assertThat(portalService.getPortal(created.token()).alreadyResponded()).isTrue();
    }

    @Test
    void invitationIsScopedToOneSession() {
        approveAll();
        CreatedInvitation created = invite();
        String otherSession = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questionService.approveAll(otherSession);
        InvitationView otherView = invitationService.create(otherSession, 7).invitation();

        assertApi(() -> invitationService.revoke(sessionId, otherView.id()), HttpStatus.NOT_FOUND, "NOT_FOUND");
        assertApi(() -> invitationService.revoke(otherSession, created.invitation().id()),
                HttpStatus.NOT_FOUND, "NOT_FOUND");
        assertThat(invitationService.list(sessionId)).hasSize(1);
        assertThat(invitationService.list(otherSession)).hasSize(1);
    }

    @Test
    void feedbackNeedsClientResponseAndUsesSeparateRatingsWithPrivacyControls() {
        approveAll();
        CreatedInvitation created = invite();
        assertApi(() -> invitationService.requestFeedback(sessionId, created.invitation().id()),
                HttpStatus.CONFLICT, "NO_CLIENT_RESPONSE");
        assertApi(() -> feedbackService.submit(created.token(), new FeedbackSubmitRequest(5, 5, 5, 5, "", false)),
                HttpStatus.CONFLICT, "FEEDBACK_NOT_REQUESTED");

        respond(created);
        InvitationView feedbackView = invitationService.requestFeedback(sessionId, created.invitation().id());
        assertThat(feedbackView.feedbackRequested()).isTrue();
        assertThat(feedbackView.briefPublished()).isTrue();

        ClientPortalView portal = portalService.getPortal(created.token());
        assertThat(portal.brief()).isNotNull();
        assertThat(portal.feedbackRequested()).isTrue();
        assertThat(portal.brief().projectTitle()).isNotBlank();

        assertValidation(() -> feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(0, 5, 5, 5, "", false)), "Choose a rating from 1 to 5", "clarity");
        assertValidation(() -> feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(5, 6, 5, 5, "", false)), "Choose a rating from 1 to 5", "usefulness");

        // Empty comment is accepted and ratings are stored separately.
        Map<String, String> ack = feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(4, 5, 3, 4, "", false));
        assertThat(ack.get("status")).isEqualTo("received");
        com.scopesignal.model.Feedback stored = repo.listFeedback().get(0);
        assertThat(stored.clarityRating()).isEqualTo(4);
        assertThat(stored.usefulnessRating()).isEqualTo(5);
        assertThat(stored.accuracyRating()).isEqualTo(3);
        assertThat(stored.overallRating()).isEqualTo(4);
        assertThat(stored.comment()).isNull();

        assertApi(() -> feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(5, 5, 5, 5, "Again", true)),
                HttpStatus.CONFLICT, "DUPLICATE_FEEDBACK");
        assertThat(portalService.getPortal(created.token()).feedbackSubmitted()).isTrue();
    }

    @Test
    void publicFeedbackCommentsNeedConsentModerationAndStayAnonymised() {
        approveAll();
        CreatedInvitation created = invite();
        respond(created);
        invitationService.requestFeedback(sessionId, created.invitation().id());
        feedbackService.submit(created.token(),
                new FeedbackSubmitRequest(5, 5, 5, 5, "Clear scope. Email me at client@example.com", true));
        String feedbackId = repo.listFeedback().get(0).id();

        // The consented review is public at once and anonymised; aggregate comments wait for moderation.
        ClientPortalService portal = portalService;
        assertThat(insightsService.satisfaction().reviews()).hasSize(1);
        assertThat(insightsService.satisfaction().reviews().get(0).comment())
                .doesNotContain("client@example.com");
        assertThat(insightsService.satisfaction().comments()).isEmpty();

        assertApi(() -> feedbackService.moderate(feedbackId, "wrong-key", true), HttpStatus.FORBIDDEN, "FORBIDDEN");
        feedbackService.moderate(feedbackId, "moderation-key", true);

        // Below threshold still hides aggregate details even when a comment is moderated.
        assertThat(insightsService.satisfaction().sufficient()).isFalse();
        assertThat(insightsService.satisfaction().comments()).isEmpty();
        assertThat(insightsService.satisfaction().reviews()).hasSize(1);
        assertThat(portal).isNotNull();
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

    private static void assertApi(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                  HttpStatus status, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
        });
    }
}
