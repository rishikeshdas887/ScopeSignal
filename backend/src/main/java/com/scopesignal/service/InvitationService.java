package com.scopesignal.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.InvitationView;

/** Creates and manages client portal invitations, their rounds and their audit history. */
@Service
public class InvitationService {

    static final int MIN_DAYS = 1;
    static final int MAX_DAYS = 30;
    static final int DEFAULT_DAYS = 7;

    private final SessionStore store;
    private final SessionRepository repository;

    public InvitationService(SessionStore store, SessionRepository repository) {
        this.store = store;
        this.repository = repository;
    }

    public synchronized CreatedInvitation create(String sessionId, Integer expiresInDays) {
        SessionState session = requireSession(sessionId);
        List<ClarificationQuestion> approved = approvedInOrder(session);
        if (approved.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Approve at least one question before you create a client invitation.",
                    Map.of("questions", "Approve at least one question first."));
        }
        int days = expiresInDays == null ? DEFAULT_DAYS : expiresInDays;
        if (days < MIN_DAYS || days > MAX_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Choose a link expiry between " + MIN_DAYS + " and " + MAX_DAYS + " days.",
                    Map.of("expiresInDays", "Use a number from " + MIN_DAYS + " to " + MAX_DAYS + "."));
        }
        Instant now = Instant.now();
        String token = SessionTokens.newAccessToken();
        Invitation invitation = new Invitation(
                UUID.randomUUID().toString(), sessionId, SessionTokens.hashToken(token), now,
                now.plus(Duration.ofDays(days)), Invitation.ACTIVE, null, false, null, null);
        InvitationRound round = new InvitationRound(
                UUID.randomUUID().toString(), invitation.id(), 1,
                approved.stream().map(ClarificationQuestion::id).toList(),
                InvitationRound.OPEN, now, now, null);
        repository.saveInvitationWithRound(invitation, round,
                audit(invitation.id(), InvitationAuditEvent.INVITATION_CREATED, 1, "FREELANCER",
                        "Invitation created with round 1 and " + approved.size() + " approved questions.", now));
        return new CreatedInvitation(view(invitation, now), token);
    }

    public List<InvitationView> list(String sessionId) {
        requireSession(sessionId);
        Instant now = Instant.now();
        return repository.findInvitationsBySession(sessionId).stream()
                .map(inv -> view(inv, now))
                .toList();
    }

    public synchronized InvitationView revoke(String sessionId, String invitationId) {
        Invitation invitation = requireInvitation(sessionId, invitationId);
        Instant now = Instant.now();
        if (Invitation.REVOKED.equals(invitation.effectiveStatus(now))) {
            return view(invitation, now);
        }
        Invitation revoked = invitation.withStatus(Invitation.REVOKED);
        repository.revokeInvitation(revoked, audit(invitation.id(), InvitationAuditEvent.REVOKED,
                latestRoundNumber(invitation.id()), "FREELANCER",
                "Invitation revoked. Draft answers were removed and the link no longer works.", now));
        return view(revoked, now);
    }

    /**
     * Publishes the next follow-up round from approved questions that were not sent yet.
     * When questionIds is null or empty, every unsent approved question is included.
     */
    public synchronized InvitationView publishRound(String sessionId, String invitationId,
                                                    List<String> questionIds) {
        SessionState session = requireSession(sessionId);
        Invitation invitation = requireInvitation(sessionId, invitationId);
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if ("EXPIRED".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_EXPIRED",
                    "This invitation has expired. Create a new link to send another round.");
        }
        if (Invitation.REVOKED.equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_REVOKED",
                    "This invitation was revoked. Create a new link to send another round.");
        }
        List<InvitationRound> rounds = new ArrayList<>(repository.findRounds(invitation.id()));
        for (InvitationRound existing : rounds) {
            if (InvitationRound.OPEN.equals(existing.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "ROUND_OPEN",
                        "Wait for the client to submit round " + existing.roundNumber()
                                + " before you publish another round.");
            }
        }
        List<ClarificationQuestion> approved = approvedInOrder(session);
        if (rounds.isEmpty() && invitation.respondedAt() != null) {
            // Legacy single-round invitation: record its first round before adding a follow-up round.
            List<String> baseIds = approved.stream()
                    .filter(q -> !isFollowUp(q))
                    .map(ClarificationQuestion::id)
                    .toList();
            if (baseIds.isEmpty()) {
                baseIds = approved.stream().map(ClarificationQuestion::id).toList();
            }
            InvitationRound base = new InvitationRound(
                    UUID.randomUUID().toString(), invitation.id(), 1, baseIds,
                    InvitationRound.ANSWERED, invitation.createdAt(), invitation.createdAt(),
                    invitation.respondedAt());
            repository.saveRound(base);
            rounds.add(base);
        }
        Set<String> approvedIds = new HashSet<>();
        for (ClarificationQuestion q : approved) {
            approvedIds.add(q.id());
        }
        Set<String> sentIds = new HashSet<>();
        int maxRound = 0;
        for (InvitationRound round : rounds) {
            sentIds.addAll(round.questionIds());
            maxRound = Math.max(maxRound, round.roundNumber());
        }
        List<String> publishIds = new ArrayList<>();
        if (questionIds != null && !questionIds.isEmpty()) {
            for (String raw : questionIds) {
                String id = raw == null ? "" : raw.trim();
                if (id.isEmpty() || !approvedIds.contains(id)) {
                    throw invalid("questionIds", "Every question in the round must be approved first.");
                }
                if (sentIds.contains(id) || publishIds.contains(id)) {
                    throw invalid("questionIds", "A question can be sent in only one round.");
                }
                publishIds.add(id);
            }
        } else {
            for (ClarificationQuestion q : approved) {
                if (!sentIds.contains(q.id())) {
                    publishIds.add(q.id());
                }
            }
        }
        if (publishIds.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Approve at least one new follow-up question before you publish a round.",
                    Map.of("questions", "Approve at least one follow-up question first."));
        }
        int roundNumber = maxRound + 1;
        InvitationRound next = new InvitationRound(
                UUID.randomUUID().toString(), invitation.id(), roundNumber, publishIds,
                InvitationRound.OPEN, now, now, null);

        Set<String> publishing = new HashSet<>(publishIds);
        List<ClarificationQuestion> questions = new ArrayList<>();
        for (ClarificationQuestion q : session.analysis().questions()) {
            questions.add(publishing.contains(q.id()) ? q.withLifecycle(ClarificationQuestion.SENT, roundNumber) : q);
        }
        AnalysisResult old = session.analysis();
        AnalysisResult updatedAnalysis = new AnalysisResult(
                old.summary(), old.requirements(), old.ambiguities(), old.missingDecisions(),
                List.copyOf(questions), old.model(), old.generatedAt());
        ScopeEvent event = ScopeEvents.of(ScopeEvent.CLARIFICATION_ACCEPTED, "FREELANCER", null, null,
                null, null, "Follow-up round " + roundNumber + " published with " + publishIds.size() + " questions.");
        SessionState updatedSession = session.withAnalysis(updatedAnalysis, now).withEvent(event, now);
        Invitation active = Invitation.ACTIVE.equals(invitation.status())
                ? invitation
                : invitation.withStatus(Invitation.ACTIVE);
        repository.publishRound(updatedSession, active, next,
                audit(invitation.id(), InvitationAuditEvent.ROUND_PUBLISHED, roundNumber, "FREELANCER",
                        "Round " + roundNumber + " published with " + publishIds.size() + " approved question(s).",
                        now));
        return view(active, now);
    }

    public List<InvitationAuditEvent> history(String sessionId, String invitationId) {
        requireSession(sessionId);
        requireInvitation(sessionId, invitationId);
        return repository.findAuditEvents(invitationId);
    }

    /** Publishes the current brief to the client, marks the clarification process complete and requests feedback. */
    public synchronized InvitationView requestFeedback(String sessionId, String invitationId) {
        requireSession(sessionId);
        Invitation invitation = requireInvitation(sessionId, invitationId);
        Instant now = Instant.now();
        String status = invitation.effectiveStatus(now);
        if ("EXPIRED".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_EXPIRED",
                    "This invitation has expired. Create a new link to ask for feedback.");
        }
        if (Invitation.REVOKED.equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_REVOKED",
                    "This invitation was revoked. Create a new link to ask for feedback.");
        }
        if (invitation.respondedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_CLIENT_RESPONSE",
                    "Wait for the client to submit answers before you request feedback.");
        }
        if (invitation.feedbackRequested() && invitation.briefPublishedAt() != null) {
            return view(invitation, now);
        }
        Invitation updated = invitation.withFeedbackRequested(true, now);
        repository.saveInvitation(updated);
        repository.addAuditEvent(audit(invitation.id(), InvitationAuditEvent.FEEDBACK_REQUESTED,
                latestRoundNumber(invitation.id()), "FREELANCER",
                "Brief published to the client and feedback requested.", now));
        return view(updated, now);
    }

    private InvitationView view(Invitation invitation, Instant now) {
        List<InvitationRound> rounds = repository.findRounds(invitation.id());
        int total = rounds.size();
        int current = 0;
        boolean open = false;
        for (InvitationRound round : rounds) {
            total = Math.max(total, round.roundNumber());
            current = Math.max(current, round.roundNumber());
            if (InvitationRound.OPEN.equals(round.status())) {
                open = true;
            }
        }
        if (rounds.isEmpty()) {
            current = 1;
            total = 1;
            open = invitation.respondedAt() == null && Invitation.ACTIVE.equals(invitation.effectiveStatus(now));
        }
        boolean draftSaved = repository.findDraft(invitation.id()).isPresent();
        return InvitationView.of(invitation, now, current, Math.max(total, current), open, draftSaved);
    }

    private int latestRoundNumber(String invitationId) {
        int max = 1;
        for (InvitationRound round : repository.findRounds(invitationId)) {
            max = Math.max(max, round.roundNumber());
        }
        return max;
    }

    private static List<ClarificationQuestion> approvedInOrder(SessionState session) {
        return session.analysis().questions().stream()
                .filter(ClarificationQuestion::approved)
                .sorted(java.util.Comparator.comparingInt(ClarificationQuestion::order))
                .toList();
    }

    static boolean isFollowUp(ClarificationQuestion q) {
        return q.parentQuestionId() != null
                || "FOLLOW_UP".equals(q.origin())
                || "AI_FOLLOW_UP".equals(q.origin())
                || (q.id() != null && q.id().startsWith("q-followup-"));
    }

    private static InvitationAuditEvent audit(String invitationId, String type, Integer round, String actor,
                                              String detail, Instant now) {
        return new InvitationAuditEvent(UUID.randomUUID().toString(), invitationId, type, round, actor,
                detail, now);
    }

    private Invitation requireInvitation(String sessionId, String invitationId) {
        Invitation invitation = repository.findInvitationById(invitationId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This invitation was not found."));
        if (!invitation.sessionId().equals(sessionId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This invitation was not found.");
        }
        return invitation;
    }

    private SessionState requireSession(String sessionId) {
        return store.get(sessionId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "This analysis session was not found. It may have expired."));
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of(field, message));
    }
}
