package com.scopesignal.persistence;

import java.util.List;
import java.util.Optional;

import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationDraft;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.SessionState;

/** Storage boundary for sessions, invitations, drafts, rounds, audit events, sign-offs and feedback. */
public interface SessionRepository {

    Optional<SessionState> findSession(String id);

    void saveSession(SessionState session);

    List<Invitation> findInvitationsBySession(String sessionId);

    Optional<Invitation> findInvitationById(String id);

    Optional<Invitation> findInvitationByTokenHash(String tokenHash);

    void saveInvitation(Invitation invitation);

    /** Saves the updated session and the invitation in one transaction. */
    boolean saveSessionAndInvitation(SessionState session, Invitation invitation);

    /** Server-persisted client draft for an invitation. */
    Optional<InvitationDraft> findDraft(String invitationId);

    /**
     * Saves a draft with optimistic concurrency. expectedVersion 0 creates a new draft.
     * Throws OptimisticLockException when another writer stored a newer version.
     */
    InvitationDraft saveDraft(InvitationDraft draft, long expectedVersion, InvitationAuditEvent audit);

    void deleteDraft(String invitationId);

    List<InvitationRound> findRounds(String invitationId);

    Optional<InvitationRound> findRound(String invitationId, int roundNumber);

    void saveRound(InvitationRound round);

    /** Creates an invitation with its first round and audit event in one transaction. */
    void saveInvitationWithRound(Invitation invitation, InvitationRound round, InvitationAuditEvent audit);

    /** Publishes a new round and updates the session questions and invitation in one transaction. */
    void publishRound(SessionState session, Invitation invitation, InvitationRound round,
                      InvitationAuditEvent audit);

    /** Saves the reconciled session, completes the invitation, marks the round answered and clears the draft. */
    void saveSubmission(SessionState session, Invitation invitation, InvitationRound round,
                        InvitationAuditEvent audit);

    /** Revokes the invitation, clears its draft and records the audit event in one transaction. */
    void revokeInvitation(Invitation invitation, InvitationAuditEvent audit);

    void addAuditEvent(InvitationAuditEvent event);

    List<InvitationAuditEvent> findAuditEvents(String invitationId);

    boolean hasAuditEvent(String invitationId, String type);

    /** Scope version sign-offs for a session. versionId null returns all sign-offs. */
    List<ScopeSignOff> findSignOffs(String sessionId, String versionId);

    Optional<ScopeSignOff> findSignOffById(String id);

    /** Appends a sign-off. Returns the already stored row when the same id is submitted again. */
    ScopeSignOff addSignOff(String sessionId, ScopeSignOff signOff);

    /** Inserts one feedback row and updates the invitation in one transaction. False when feedback already exists. */
    boolean saveFeedbackAndCompleteInvitation(Invitation invitation, Feedback feedback);

    boolean hasFeedback(String invitationId);

    Optional<Feedback> findFeedbackById(String id);

    void saveFeedback(Feedback feedback);

    List<Feedback> listFeedback();

    /** "postgres" when a database is configured, otherwise "memory". */
    String mode();
}
