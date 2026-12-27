package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientDraftView;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientQuestion;
import com.scopesignal.web.dto.ClientRoundView;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.DraftSaveRequest;
import com.scopesignal.web.dto.InvitationView;
import com.scopesignal.web.dto.QuestionInput;

class PortalRound3Test {

    private SessionStore store;
    private SessionRepository repo;
    private AnalysisService analysisService;
    private QuestionService questionService;
    private ResponseService responseService;
    private BriefService briefService;
    private InvitationService invitationService;
    private ClientPortalService portalService;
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
        sessionId = analysisService.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        questionService.approveAll(sessionId);
    }

    private CreatedInvitation invite() {
        return invitationService.create(sessionId, 7);
    }

    private String vagueQuestionId() {
        return store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(q -> q.text().toLowerCase().contains("attractive"))
                .findFirst().orElseThrow().id();
    }

    private void approveOnly(String questionId) {
        SessionState session = store.get(sessionId).orElseThrow();
        List<QuestionInput> inputs = new ArrayList<>();
        for (ClarificationQuestion q : session.analysis().questions()) {
            inputs.add(new QuestionInput(q.id(), q.text(), q.reason(), q.priority(), q.priorityReason(),
                    q.answerType(), q.options(), q.allowOther(), q.allowNotDecided(),
                    q.relatedRequirementIds(), q.id().equals(questionId), q.origin(), q.order()));
        }
        questionService.replaceQuestions(sessionId, inputs);
    }

    @Test
    void draftAutosavesOnServerWithOptimisticVersionAndIsScopedToInvitation() {
        CreatedInvitation first = invite();
        CreatedInvitation second = invite();
        String qid = vagueQuestionId();

        ClientDraftView saved = portalService.saveDraft(first.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "  Modern and calm  ")), 0L));
        assertThat(saved.status()).isEqualTo("saved");
        assertThat(saved.roundNumber()).isEqualTo(1);
        assertThat(saved.version()).isEqualTo(1);
        assertThat(saved.answers()).containsEntry(qid, "Modern and calm");

        ClientPortalView restored = portalService.getPortal(first.token());
        assertThat(restored.draftRestored()).isTrue();
        assertThat(restored.draftVersion()).isEqualTo(1);
        assertThat(restored.draftAnswers()).containsEntry(qid, "Modern and calm");
        assertThat(restored.answeredCount()).isEqualTo(1);
        assertThat(restored.totalQuestions()).isEqualTo(restored.questions().size());

        // An older tab cannot overwrite the newer draft.
        assertApi(() -> portalService.saveDraft(first.token(),
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Old tab value")), 0L)),
                HttpStatus.CONFLICT, "DRAFT_CONFLICT");
        ClientDraftView updated = portalService.saveDraft(first.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Minimal and clean")), 1L));
        assertThat(updated.version()).isEqualTo(2);
        // Saving the same content again is idempotent and keeps the version.
        ClientDraftView same = portalService.saveDraft(first.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Minimal and clean")), 2L));
        assertThat(same.version()).isEqualTo(2);

        // A second invitation has its own draft and cannot see the first draft.
        ClientDraftView other = portalService.saveDraft(second.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Other project")), 0L));
        assertThat(other.version()).isEqualTo(1);
        assertThat(portalService.getPortal(first.token()).draftAnswers()).containsEntry(qid, "Minimal and clean");
        assertThat(portalService.getPortal(second.token()).draftAnswers()).containsEntry(qid, "Other project");

        assertApi(() -> portalService.saveDraft(first.token(),
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput("q-not-in-round", "Nope")), 2L)),
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
        assertApi(() -> portalService.saveDraft(first.token(),
                        new DraftSaveRequest(9, List.of(new ClientAnswerInput(qid, "Wrong round")), 2L)),
                HttpStatus.CONFLICT, "ROUND_CHANGED");
        assertApi(() -> portalService.saveDraft("not-a-real-token-that-is-long-enough-000",
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "No access")), 0L)),
                HttpStatus.NOT_FOUND, "NOT_FOUND");
    }

    @Test
    void multiRoundInvitationPreservesEarlierAnswersAndPublishesApprovedFollowUp() {
        CreatedInvitation created = invite();
        String qid = vagueQuestionId();
        ClientPortalView roundOne = portalService.getPortal(created.token());
        assertThat(roundOne.currentRound()).isEqualTo(1);
        assertThat(roundOne.totalRounds()).isEqualTo(1);
        assertThat(roundOne.questions()).hasSize(10);
        assertThat(roundOne.questions()).extracting(q -> q.id()).doesNotContainNull();

        portalService.saveDraft(created.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "We want a clean, modern look.")), 0L));
        portalService.saveDraft(created.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "We want a clean, modern look.")), 1L));
        portalService.saveDraft(created.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Clean and modern, please.")), 1L));
        Map<String, String> ack = portalService.submitResponse(created.token(),
                new ClientSubmissionRequest(List.of(new ClientAnswerInput(qid, "We want a clean, modern look.")), 1));
        assertThat(ack.get("status")).isEqualTo("received");
        assertThat(ack.get("roundNumber")).isEqualTo("1");

        SessionState afterSubmit = store.get(sessionId).orElseThrow();
        ClientResponse firstResponse = afterSubmit.responses().get(0);
        ResponseAnswer vague = firstResponse.answers().stream()
                .filter(a -> a.questionId().equals(qid)).findFirst().orElseThrow();
        assertThat(vague.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(vague.decisionState()).isEqualTo(ResponseAnswer.DRAFT);
        assertThat(vague.answerText()).isEqualTo("We want a clean, modern look.");

        ClarificationQuestion followUp = afterSubmit.analysis().questions().stream()
                .filter(q -> vague.questionId().equals(q.parentQuestionId())).findFirst().orElseThrow();
        assertThat(followUp.id()).isEqualTo("q-followup-" + vague.id());
        assertThat(followUp.parentQuestionId()).isEqualTo(qid);
        assertThat(followUp.origin()).isEqualTo("FOLLOW_UP");
        assertThat(followUp.approved()).isFalse();
        assertThat(followUp.lifecycleState()).isEqualTo(ClarificationQuestion.DRAFT);
        assertThat(followUp.roundNumber()).isZero();

        // The completed round cannot be submitted or drafted again.
        assertApi(() -> portalService.submitResponse(created.token(),
                        new ClientSubmissionRequest(List.of(new ClientAnswerInput(qid, "Again")), 1)),
                HttpStatus.CONFLICT, "INVITATION_COMPLETED");
        assertApi(() -> portalService.saveDraft(created.token(),
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Late draft")), 0L)),
                HttpStatus.CONFLICT, "INVITATION_COMPLETED");
        assertThat(repo.findDraft(created.invitation().id())).isEmpty();

        // A draft follow-up cannot be published until the freelancer approves it.
        assertApi(() -> invitationService.publishRound(sessionId, created.invitation().id(), null),
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");

        // Edit and approve the follow-up. Lineage must survive the freelancer edit.
        approveOnly(followUp.id());
        ClarificationQuestion edited = store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(q -> q.id().equals(followUp.id())).findFirst().orElseThrow();
        assertThat(edited.approved()).isTrue();
        assertThat(edited.parentQuestionId()).isEqualTo(qid);

        InvitationView published = invitationService.publishRound(sessionId, created.invitation().id(), null);
        assertThat(published.status()).isEqualTo("ACTIVE");
        assertThat(published.currentRound()).isEqualTo(2);
        assertThat(published.totalRounds()).isEqualTo(2);
        assertThat(published.openRound()).isTrue();
        InvitationRound storedRound = repo.findRounds(created.invitation().id()).stream()
                .filter(r -> r.roundNumber() == 2).findFirst().orElseThrow();
        assertThat(storedRound.questionIds()).containsExactly(followUp.id());
        assertThat(storedRound.status()).isEqualTo(InvitationRound.OPEN);

        ClientPortalView roundTwo = portalService.getPortal(created.token());
        assertThat(roundTwo.currentRound()).isEqualTo(2);
        assertThat(roundTwo.alreadyResponded()).isFalse();
        assertThat(roundTwo.questions()).extracting(q -> q.id()).containsExactly(followUp.id());
        assertThat(roundTwo.questions().get(0).whyAsked()).isNotBlank();
        assertThat(roundTwo.rounds()).hasSize(2);
        ClientRoundView firstRoundView = roundTwo.rounds().get(0);
        assertThat(firstRoundView.roundNumber()).isEqualTo(1);
        assertThat(firstRoundView.status()).isEqualTo(InvitationRound.ANSWERED);
        assertThat(firstRoundView.answers()).containsEntry(qid, "We want a clean, modern look.");

        // The next round uses its own draft version and round number.
        assertApi(() -> portalService.submitResponse(created.token(),
                        new ClientSubmissionRequest(List.of(new ClientAnswerInput(followUp.id(), "Clean")), 1)),
                HttpStatus.CONFLICT, "ROUND_CHANGED");
        portalService.saveDraft(created.token(),
                new DraftSaveRequest(2, List.of(new ClientAnswerInput(followUp.id(), "Minimal and typography-led")), 0L));
        portalService.submitResponse(created.token(),
                new ClientSubmissionRequest(List.of(new ClientAnswerInput(followUp.id(), "Minimal and typography-led")), 2));

        SessionState done = store.get(sessionId).orElseThrow();
        assertThat(done.responses()).hasSize(2);
        assertThat(done.responses().get(0).answers()).anyMatch(a -> a.questionId().equals(qid)
                && a.answerText().equals("We want a clean, modern look."));
        assertThat(done.responses().get(1).answers()).anyMatch(a -> a.questionId().equals(followUp.id())
                && a.answerText().equals("Minimal and typography-led"));
        assertThat(done.analysis().questions().stream().filter(q -> q.id().equals(qid)).findFirst().orElseThrow()
                .lifecycleState()).isEqualTo(ClarificationQuestion.ANSWERED);
        assertThat(done.analysis().questions().stream().filter(q -> q.id().equals(followUp.id())).findFirst()
                .orElseThrow().lifecycleState()).isEqualTo(ClarificationQuestion.ANSWERED);

        ClientPortalView finished = portalService.getPortal(created.token());
        assertThat(finished.alreadyResponded()).isTrue();
        assertThat(finished.rounds()).extracting(ClientRoundView::status)
                .containsExactly(InvitationRound.ANSWERED, InvitationRound.ANSWERED);

        // History records draft saves, submissions and publication in order.
        List<InvitationAuditEvent> history = invitationService.history(sessionId, created.invitation().id());
        assertThat(history).extracting(InvitationAuditEvent::type).contains(
                InvitationAuditEvent.DRAFT_CREATED,
                InvitationAuditEvent.DRAFT_UPDATED,
                InvitationAuditEvent.SUBMITTED,
                InvitationAuditEvent.ROUND_PUBLISHED);
        assertThat(history).anyMatch(e -> e.roundNumber() != null && e.roundNumber() == 2
                && e.type().equals(InvitationAuditEvent.ROUND_PUBLISHED));
        assertThat(history).extracting(InvitationAuditEvent::type).doesNotContain("TOKEN");
    }

    @Test
    void expiryAndRevocationRemoveDraftsAndRecordOneAuditEvent() {
        CreatedInvitation expired = invite();
        String qid = vagueQuestionId();
        portalService.saveDraft(expired.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Private draft")), 0L));
        assertThat(repo.findDraft(expired.invitation().id())).isPresent();

        Invitation stored = repo.findInvitationById(expired.invitation().id()).orElseThrow();
        repo.saveInvitation(new Invitation(stored.id(), stored.sessionId(), stored.tokenHash(),
                stored.createdAt(), Instant.now().minus(1, ChronoUnit.HOURS), Invitation.ACTIVE,
                stored.respondedAt(), stored.feedbackRequested(), stored.feedbackSubmittedAt(),
                stored.briefPublishedAt()));

        assertApi(() -> portalService.getPortal(expired.token()), HttpStatus.GONE, "INVITATION_EXPIRED");
        assertApi(() -> portalService.getPortal(expired.token()), HttpStatus.GONE, "INVITATION_EXPIRED");
        assertApi(() -> portalService.saveDraft(expired.token(),
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "After expiry")), 1L)),
                HttpStatus.GONE, "INVITATION_EXPIRED");
        assertThat(repo.findDraft(expired.invitation().id())).isEmpty();
        assertThat(repo.findAuditEvents(expired.invitation().id()).stream()
                .filter(e -> e.type().equals(InvitationAuditEvent.EXPIRED)).count()).isEqualTo(1);
        assertThat(invitationService.history(sessionId, expired.invitation().id()))
                .noneMatch(e -> e.detail().contains("Private draft"));

        CreatedInvitation revoked = invite();
        portalService.saveDraft(revoked.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Draft before revoke")), 0L));
        invitationService.revoke(sessionId, revoked.invitation().id());
        assertThat(repo.findDraft(revoked.invitation().id())).isEmpty();
        assertApi(() -> portalService.getPortal(revoked.token()), HttpStatus.GONE, "INVITATION_REVOKED");
        assertThat(invitationService.history(sessionId, revoked.invitation().id()))
                .extracting(InvitationAuditEvent::type).contains(InvitationAuditEvent.REVOKED);
    }

    @Test
    void unapprovedQuestionIsHiddenFromPortalEvenAfterPublishing() {
        CreatedInvitation created = invite();
        String qid = vagueQuestionId();
        // Save a draft answer first; it must not leak after the question is unapproved.
        portalService.saveDraft(created.token(),
                new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Private draft answer")), 0L));
        assertThat(portalService.getPortal(created.token()).questions())
                .extracting(ClientQuestion::id).contains(qid);

        setApproved(qid, false);

        ClientPortalView hidden = portalService.getPortal(created.token());
        assertThat(hidden.questions()).extracting(ClientQuestion::id).doesNotContain(qid);
        assertThat(hidden.draftAnswers()).doesNotContainKey(qid);
        assertThat(hidden.rounds()).flatExtracting(ClientRoundView::questions)
                .extracting(ClientQuestion::id).doesNotContain(qid);
        assertApi(() -> portalService.saveDraft(created.token(),
                        new DraftSaveRequest(1, List.of(new ClientAnswerInput(qid, "Still hidden")), 1L)),
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
        assertApi(() -> portalService.submitResponse(created.token(),
                        new ClientSubmissionRequest(List.of(new ClientAnswerInput(qid, "Still hidden")))),
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");

        setApproved(qid, true);
        assertThat(portalService.getPortal(created.token()).questions())
                .extracting(ClientQuestion::id).contains(qid);
    }

    private void setApproved(String questionId, boolean approved) {
        SessionState session = store.get(sessionId).orElseThrow();
        List<QuestionInput> inputs = new ArrayList<>();
        for (ClarificationQuestion q : session.analysis().questions()) {
            inputs.add(new QuestionInput(q.id(), q.text(), q.reason(), q.priority(), q.priorityReason(),
                    q.answerType(), q.options(), q.allowOther(), q.allowNotDecided(),
                    q.relatedRequirementIds(), q.id().equals(questionId) ? approved : q.approved(),
                    q.origin(), q.order()));
        }
        questionService.replaceQuestions(sessionId, inputs);
    }

    private static void assertApi(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                  HttpStatus status, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
        });
    }
}
