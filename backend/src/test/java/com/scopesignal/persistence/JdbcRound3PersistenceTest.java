package com.scopesignal.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationDraft;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.SessionState;
import com.scopesignal.service.AnalysisService;
import com.scopesignal.service.AnalysisServiceTest;
import com.scopesignal.service.BriefService;
import com.scopesignal.service.ClientPortalService;
import com.scopesignal.service.FeedbackService;
import com.scopesignal.service.InsightsService;
import com.scopesignal.service.InvitationService;
import com.scopesignal.service.QuestionService;
import com.scopesignal.service.ResponseReconciler;
import com.scopesignal.service.ResponseService;
import com.scopesignal.service.ScopeSignOffService;
import com.scopesignal.service.SessionStore;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ClientAnswerInput;
import com.scopesignal.web.dto.ClientDraftView;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.DraftSaveRequest;
import com.scopesignal.web.dto.InvitationView;
import com.scopesignal.web.dto.QuestionInput;
import com.scopesignal.web.dto.ScopeSignOffRequest;
import com.scopesignal.web.dto.ScopeVersionComparison;

class JdbcRound3PersistenceTest {

    private static final class Stack {
        final javax.sql.DataSource pool;
        final JdbcSessionRepository repo;
        final SessionStore store;
        final AnalysisService analysis;
        final QuestionService questions;
        final ResponseService responses;
        final BriefService briefs;
        final InvitationService invitations;
        final ClientPortalService portal;
        final FeedbackService feedback;
        final InsightsService insights;
        final ScopeSignOffService signOffs;

        Stack(javax.sql.DataSource pool) {
            this.pool = pool;
            this.repo = new JdbcSessionRepository(pool);
            this.store = new SessionStore(repo);
            this.analysis = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store);
            this.questions = new QuestionService(store);
            this.responses = new ResponseService(store, new ResponseReconciler());
            this.briefs = new BriefService(store);
            this.invitations = new InvitationService(store, repo);
            this.portal = new ClientPortalService(store, repo, responses, briefs);
            this.feedback = new FeedbackService(portal, repo, "moderation-key");
            this.insights = new InsightsService(store, feedback, 5);
            this.signOffs = new ScopeSignOffService(store, repo, insights);
        }
    }

    @Test
    void draftsRoundsAuditSignOffsAndVersionsSurviveRealRestartAndUseOptimisticLocks() {
        String token;
        String sessionId;
        CreatedInvitation created;
        String vagueQ;
        String firstDraftAnswer = "We want a clean, modern look.";

        try (com.zaxxer.hikari.HikariDataSource poolOne = TestDatabase.create(2)) {
            Stack one = new Stack(poolOne);
            sessionId = one.analysis.analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
            assertThat(sessionId).isNotBlank();
            one.questions.approveAll(sessionId);
            vagueQ = one.store.get(sessionId).orElseThrow().analysis().questions().stream()
                    .filter(q -> q.text().toLowerCase().contains("attractive"))
                    .findFirst().orElseThrow().id();
            created = one.invitations.create(sessionId, 7);
            token = created.token();
            ClientDraftView draft = one.portal.saveDraft(token,
                    new DraftSaveRequest(1, List.of(new ClientAnswerInput(vagueQ, firstDraftAnswer)), 0L));
            assertThat(draft.version()).isEqualTo(1);
            assertThat(one.repo.findRounds(created.invitation().id())).hasSize(1);
            assertThat(one.repo.findAuditEvents(created.invitation().id()))
                    .extracting(InvitationAuditEvent::type).contains(InvitationAuditEvent.INVITATION_CREATED,
                            InvitationAuditEvent.DRAFT_CREATED);
        }

        // A fresh pool and service stack simulate a backend restart against the same PostgreSQL database.
        try (com.zaxxer.hikari.HikariDataSource poolTwo = TestDatabase.create(2)) {
            Stack two = new Stack(poolTwo);
            ClientPortalView resumed = two.portal.getPortal(token);
            assertThat(resumed.draftRestored()).isTrue();
            assertThat(resumed.draftVersion()).isEqualTo(1);
            assertThat(resumed.draftAnswers()).containsEntry(vagueQ, firstDraftAnswer);
            assertThat(resumed.currentRound()).isEqualTo(1);
            assertThat(resumed.totalRounds()).isEqualTo(1);

            // A stale version from another writer is rejected by the database-level optimistic lock.
            assertApi(() -> two.portal.saveDraft(token,
                            new DraftSaveRequest(1, List.of(new ClientAnswerInput(vagueQ, "Stale writer")), 0L)),
                    HttpStatus.CONFLICT, "DRAFT_CONFLICT");
            InvitationDraft stale = new InvitationDraft(created.invitation().id(), 1,
                    Map.of(vagueQ, "Stale direct write"), 0, Instant.now());
            assertThatThrownBy(() -> two.repo.saveDraft(stale, 0, null))
                    .isInstanceOf(OptimisticLockException.class);

            Map<String, String> ack = two.portal.submitResponse(token, new ClientSubmissionRequest(
                    List.of(new ClientAnswerInput(vagueQ, firstDraftAnswer)), 1));
            assertThat(ack.get("status")).isEqualTo("received");
            assertThat(two.repo.findDraft(created.invitation().id())).isEmpty();
            SessionState afterRoundOne = two.store.get(sessionId).orElseThrow();
            ClarificationQuestion followUp = afterRoundOne.analysis().questions().stream()
                    .filter(q -> q.parentQuestionId() != null && q.parentQuestionId().equals(vagueQ))
                    .findFirst().orElseThrow();
            assertThat(followUp.approved()).isFalse();
            assertThat(followUp.origin()).isEqualTo("FOLLOW_UP");

            // Approve only the follow-up and publish round 2; lineage survives the JDBC round trip.
            List<QuestionInput> inputs = new ArrayList<>();
            for (ClarificationQuestion q : afterRoundOne.analysis().questions()) {
                inputs.add(new QuestionInput(q.id(), q.text(), q.reason(), q.priority(), q.priorityReason(),
                        q.answerType(), q.options(), q.allowOther(), q.allowNotDecided(),
                        q.relatedRequirementIds(), q.id().equals(followUp.id()), q.origin(), q.order()));
            }
            two.questions.replaceQuestions(sessionId, inputs);
            ClarificationQuestion reloadedFollowUp = two.store.get(sessionId).orElseThrow()
                    .analysis().questions().stream().filter(q -> q.id().equals(followUp.id()))
                    .findFirst().orElseThrow();
            assertThat(reloadedFollowUp.parentQuestionId()).isEqualTo(vagueQ);
            assertThat(reloadedFollowUp.approved()).isTrue();
            InvitationView published = two.invitations.publishRound(sessionId, created.invitation().id(), null);
            assertThat(published.currentRound()).isEqualTo(2);
            assertThat(published.openRound()).isTrue();
            assertThat(two.repo.findRounds(created.invitation().id()).stream()
                    .filter(r -> r.roundNumber() == 2).findFirst().orElseThrow().status())
                    .isEqualTo(InvitationRound.OPEN);

            ClientPortalView roundTwo = two.portal.getPortal(token);
            assertThat(roundTwo.currentRound()).isEqualTo(2);
            assertThat(roundTwo.questions()).extracting(q -> q.id()).containsExactly(followUp.id());
            assertThat(roundTwo.rounds()).hasSize(2);
            assertThat(roundTwo.rounds().get(0).answers()).containsEntry(vagueQ, firstDraftAnswer);
            two.portal.saveDraft(token, new DraftSaveRequest(2,
                    List.of(new ClientAnswerInput(followUp.id(), "Minimal and typography-led")), 0L));
        }

        try (com.zaxxer.hikari.HikariDataSource poolThree = TestDatabase.create(2)) {
            Stack three = new Stack(poolThree);
            ClientPortalView resumedRoundTwo = three.portal.getPortal(token);
            assertThat(resumedRoundTwo.currentRound()).isEqualTo(2);
            assertThat(resumedRoundTwo.draftRestored()).isTrue();
            assertThat(resumedRoundTwo.draftAnswers())
                    .containsEntry(storeFollowUpId(token, three, vagueQ), "Minimal and typography-led");
            String followUpId = storeFollowUpId(token, three, vagueQ);
            three.portal.submitResponse(token, new ClientSubmissionRequest(
                    List.of(new ClientAnswerInput(followUpId, "Minimal and typography-led")), 2));

            SessionState session = three.store.get(sessionId).orElseThrow();
            assertThat(session.responses()).hasSize(2);
            ClientResponse first = session.responses().get(0);
            ResponseAnswer vagueAnswer = first.answers().stream()
                    .filter(a -> a.questionId().equals(vagueQ)).findFirst().orElseThrow();
            assertThat(vagueAnswer.decisionState()).isEqualTo(ResponseAnswer.DRAFT);
            List<ClientResponse> reviewed = three.responses.updateAnswer(sessionId, first.id(), vagueAnswer.id(),
                    new AnswerUpdateRequest(vagueAnswer.state(), vagueAnswer.answerText(),
                            "The style is minimal and typography-led.", true, "APPROVE", null));
            ResponseAnswer approved = reviewed.get(0).answers().stream()
                    .filter(a -> a.id().equals(vagueAnswer.id())).findFirst().orElseThrow();
            assertThat(approved.decisionState()).isEqualTo(ResponseAnswer.APPROVED);
            assertThat(approved.appliedRequirementId()).isNotBlank();

            List<ScopeVersion> versions = three.insights.versions(sessionId);
            assertThat(versions).hasSizeGreaterThanOrEqualTo(2);
            ScopeVersion latest = versions.get(versions.size() - 1);
            ScopeVersion initial = versions.get(0);
            assertThat(latest.hashValid()).isTrue();
            assertThat(initial.hashValid()).isTrue();

            String requestId = UUID.randomUUID().toString();
            ScopeSignOff saved = three.signOffs.create(sessionId, latest.id(), new ScopeSignOffRequest(
                    requestId, initial.id(), "Add the confirmed style requirement from the client answer.",
                    "Rishikesh Das", "APPROVED", "Client answered the follow-up round.",
                    "Client response " + first.id(), first.id(),
                    List.of(approved.appliedRequirementId()), List.of("Visual style")));
            assertThat(saved.id()).isEqualTo(requestId);
            // Idempotent retry with the same request id leaves one row.
            assertThat(three.signOffs.create(sessionId, latest.id(), new ScopeSignOffRequest(
                    requestId, initial.id(), "Add the confirmed style requirement from the client answer.",
                    "Rishikesh Das", "APPROVED", "Client answered the follow-up round.",
                    "Client response " + first.id(), first.id(),
                    List.of(approved.appliedRequirementId()), List.of("Visual style"))).id())
                    .isEqualTo(requestId);
            assertThat(three.repo.findAuditEvents(created.invitation().id()))
                    .extracting(InvitationAuditEvent::type).contains(
                            InvitationAuditEvent.ROUND_PUBLISHED, InvitationAuditEvent.SUBMITTED);
        }

        try (com.zaxxer.hikari.HikariDataSource poolFour = TestDatabase.create(2)) {
            Stack four = new Stack(poolFour);
            ClientPortalView finished = four.portal.getPortal(token);
            assertThat(finished.alreadyResponded()).isTrue();
            assertThat(finished.rounds()).extracting(r -> r.status()).containsExactly("ANSWERED", "ANSWERED");
            List<InvitationRound> rounds = four.repo.findRounds(created.invitation().id());
            assertThat(rounds).hasSize(2);
            assertThat(rounds).extracting(InvitationRound::status).containsOnly(InvitationRound.ANSWERED);
            List<InvitationAuditEvent> history = four.repo.findAuditEvents(created.invitation().id());
            assertThat(history).extracting(InvitationAuditEvent::type).contains(
                    InvitationAuditEvent.INVITATION_CREATED, InvitationAuditEvent.DRAFT_CREATED,
                    InvitationAuditEvent.SUBMITTED, InvitationAuditEvent.ROUND_PUBLISHED);
            assertThat(history.stream().filter(e -> e.type().equals(InvitationAuditEvent.SUBMITTED)).count())
                    .isEqualTo(2);

            List<ScopeVersion> versions = four.insights.versions(sessionId);
            ScopeVersion initial = versions.get(0);
            ScopeVersion latest = versions.get(versions.size() - 1);
            assertThat(latest.hashValid()).isTrue();
            ScopeVersionComparison comparison = four.insights.compare(sessionId, initial.id(), latest.id());
            assertThat(comparison.toHashValid()).isTrue();
            assertThat(comparison.added() + comparison.modified()).isGreaterThanOrEqualTo(1);
            assertThat(comparison.impact()).isNotNull();
            assertThat(comparison.impact().budgetCalculable()).isFalse();
            List<ScopeSignOff> signOffs = four.signOffs.list(sessionId, latest.id());
            assertThat(signOffs).hasSize(1);
            assertThat(signOffs.get(0).reviewer()).isEqualTo("Rishikesh Das");
            assertThat(four.signOffs.impactReport(sessionId, initial.id(), latest.id()))
                    .contains("# ScopeSignal impact report")
                    .contains("Latest decision: **APPROVED** by Rishikesh Das")
                    .contains(latest.snapshotHash());
        }
    }

    private static String storeFollowUpId(String token, Stack stack, String vagueQ) {
        String sessionId = stack.repo.findInvitationByTokenHash(
                com.scopesignal.security.SessionTokens.hashToken(token)).orElseThrow().sessionId();
        return stack.store.get(sessionId).orElseThrow().analysis().questions().stream()
                .filter(q -> vagueQ.equals(q.parentQuestionId())).findFirst().orElseThrow().id();
    }

    private static void assertApi(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                  HttpStatus status, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
        });
    }
}
