package com.scopesignal.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.SessionState;
import com.scopesignal.persistence.SessionRepository;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.InvitationView;

/** Creates and manages client portal invitations for one analysis. Only token hashes are stored. */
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
        long approved = session.analysis().questions().stream().filter(ClarificationQuestion::approved).count();
        if (approved == 0) {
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
        repository.saveInvitation(invitation);
        return new CreatedInvitation(InvitationView.of(invitation, now), token);
    }

    public List<InvitationView> list(String sessionId) {
        requireSession(sessionId);
        Instant now = Instant.now();
        return repository.findInvitationsBySession(sessionId).stream()
                .map(inv -> InvitationView.of(inv, now))
                .toList();
    }

    public synchronized InvitationView revoke(String sessionId, String invitationId) {
        Invitation invitation = requireInvitation(sessionId, invitationId);
        Instant now = Instant.now();
        if (Invitation.REVOKED.equals(invitation.effectiveStatus(now))) {
            return InvitationView.of(invitation, now);
        }
        Invitation revoked = invitation.withStatus(Invitation.REVOKED);
        repository.saveInvitation(revoked);
        return InvitationView.of(revoked, now);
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
        if (Invitation.COMPLETED.equals(status) && !invitation.feedbackRequested()) {
            // Completed means the client answered; feedback can now be requested and the brief published.
        }
        Invitation updated = invitation.withFeedbackRequested(true, now);
        repository.saveInvitation(updated);
        return InvitationView.of(updated, now);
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
}
