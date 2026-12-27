package com.scopesignal.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationDraft;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.SessionState;

/**
 * In-memory repository for local development and tests. Data is lost when the
 * process restarts. The health endpoint reports "memory" so this is never
 * presented as permanent storage.
 */
public class InMemorySessionRepository implements SessionRepository {

    static final Duration TTL = Duration.ofHours(2);
    static final int MAX_SESSIONS = 100;
    private static final Pattern SESSION_ID =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private final Map<String, SessionState> sessions = new LinkedHashMap<>();
    private final Map<String, Invitation> invitations = new LinkedHashMap<>();
    private final Map<String, Feedback> feedback = new LinkedHashMap<>();
    private final Map<String, InvitationDraft> drafts = new LinkedHashMap<>();
    private final Map<String, InvitationRound> rounds = new LinkedHashMap<>();
    private final Map<String, InvitationAuditEvent> audit = new LinkedHashMap<>();
    private final Map<String, ScopeSignOff> signOffs = new LinkedHashMap<>();

    @Override
    public synchronized Optional<SessionState> findSession(String id) {
        evictExpired();
        if (id == null || !SESSION_ID.matcher(id).matches()) {
            return Optional.empty();
        }
        return Optional.ofNullable(sessions.get(id));
    }

    @Override
    public synchronized void saveSession(SessionState session) {
        evictExpired();
        SessionState existing = sessions.get(session.id());
        if (existing == null) {
            if (session.version() > 0) {
                throw new OptimisticLockException(
                        "Session was updated by another writer: " + session.id());
            }
            if (sessions.size() >= MAX_SESSIONS) {
                sessions.values().stream()
                        .min(Comparator.comparing(SessionState::createdAt))
                        .ifPresent(oldest -> sessions.remove(oldest.id()));
            }
            sessions.put(session.id(), session.withVersion(1));
            return;
        }
        if (session.version() <= 0 || existing.version() != session.version()) {
            throw new OptimisticLockException(
                    "Session was updated by another writer: " + session.id());
        }
        sessions.put(session.id(), session.withVersion(existing.version() + 1));
    }

    @Override
    public synchronized List<Invitation> findInvitationsBySession(String sessionId) {
        List<Invitation> out = new ArrayList<>();
        for (Invitation invitation : invitations.values()) {
            if (invitation.sessionId().equals(sessionId)) {
                out.add(invitation);
            }
        }
        out.sort(Comparator.comparing(Invitation::createdAt).reversed());
        return List.copyOf(out);
    }

    @Override
    public synchronized Optional<Invitation> findInvitationById(String id) {
        return Optional.ofNullable(invitations.get(id));
    }

    @Override
    public synchronized Optional<Invitation> findInvitationByTokenHash(String tokenHash) {
        return invitations.values().stream()
                .filter(inv -> inv.tokenHash().equals(tokenHash))
                .findFirst();
    }

    @Override
    public synchronized void saveInvitation(Invitation invitation) {
        invitations.put(invitation.id(), invitation);
    }

    @Override
    public synchronized boolean saveSessionAndInvitation(SessionState session, Invitation invitation) {
        saveSession(session);
        saveInvitation(invitation);
        return true;
    }

    @Override
    public synchronized Optional<InvitationDraft> findDraft(String invitationId) {
        return Optional.ofNullable(drafts.get(invitationId));
    }

    @Override
    public synchronized InvitationDraft saveDraft(InvitationDraft draft, long expectedVersion,
                                                  InvitationAuditEvent event) {
        InvitationDraft existing = drafts.get(draft.invitationId());
        long nextVersion;
        if (expectedVersion <= 0) {
            if (existing != null) {
                throw new OptimisticLockException("Draft was updated by another writer.");
            }
            nextVersion = 1;
        } else {
            if (existing == null || existing.version() != expectedVersion) {
                throw new OptimisticLockException("Draft was updated by another writer.");
            }
            nextVersion = existing.version() + 1;
        }
        InvitationDraft saved = new InvitationDraft(draft.invitationId(), draft.roundNumber(),
                draft.answers(), nextVersion, draft.updatedAt());
        drafts.put(saved.invitationId(), saved);
        addAuditEvent(event);
        return saved;
    }

    @Override
    public synchronized void deleteDraft(String invitationId) {
        drafts.remove(invitationId);
    }

    @Override
    public synchronized List<InvitationRound> findRounds(String invitationId) {
        List<InvitationRound> out = new ArrayList<>();
        for (InvitationRound round : rounds.values()) {
            if (round.invitationId().equals(invitationId)) {
                out.add(round);
            }
        }
        out.sort(Comparator.comparingInt(InvitationRound::roundNumber));
        return List.copyOf(out);
    }

    @Override
    public synchronized Optional<InvitationRound> findRound(String invitationId, int roundNumber) {
        return rounds.values().stream()
                .filter(r -> r.invitationId().equals(invitationId) && r.roundNumber() == roundNumber)
                .findFirst();
    }

    @Override
    public synchronized void saveRound(InvitationRound round) {
        ensureRoundKeyFree(round, null);
        rounds.put(round.id(), round);
    }

    @Override
    public synchronized void saveInvitationWithRound(Invitation invitation, InvitationRound round,
                                                     InvitationAuditEvent event) {
        ensureRoundKeyFree(round, null);
        invitations.put(invitation.id(), invitation);
        rounds.put(round.id(), round);
        addAuditEvent(event);
    }

    @Override
    public synchronized void publishRound(SessionState session, Invitation invitation, InvitationRound round,
                                          InvitationAuditEvent event) {
        saveSession(session);
        ensureRoundKeyFree(round, round.id());
        invitations.put(invitation.id(), invitation);
        rounds.put(round.id(), round);
        addAuditEvent(event);
    }

    @Override
    public synchronized void saveSubmission(SessionState session, Invitation invitation, InvitationRound round,
                                            InvitationAuditEvent event) {
        saveSession(session);
        InvitationRound existing = rounds.get(round.id());
        if (existing != null && !InvitationRound.OPEN.equals(existing.status())) {
            throw new OptimisticLockException("This round was already submitted.");
        }
        ensureRoundKeyFree(round, round.id());
        invitations.put(invitation.id(), invitation);
        rounds.put(round.id(), round);
        drafts.remove(invitation.id());
        addAuditEvent(event);
    }

    @Override
    public synchronized void revokeInvitation(Invitation invitation, InvitationAuditEvent event) {
        invitations.put(invitation.id(), invitation);
        drafts.remove(invitation.id());
        addAuditEvent(event);
    }

    @Override
    public synchronized void addAuditEvent(InvitationAuditEvent event) {
        if (event != null) {
            audit.putIfAbsent(event.id(), event);
        }
    }

    @Override
    public synchronized List<InvitationAuditEvent> findAuditEvents(String invitationId) {
        List<InvitationAuditEvent> out = new ArrayList<>();
        for (InvitationAuditEvent event : audit.values()) {
            if (event.invitationId().equals(invitationId)) {
                out.add(event);
            }
        }
        out.sort(Comparator.comparing(InvitationAuditEvent::createdAt));
        return List.copyOf(out);
    }

    @Override
    public synchronized boolean hasAuditEvent(String invitationId, String type) {
        return audit.values().stream()
                .anyMatch(e -> e.invitationId().equals(invitationId) && e.type().equals(type));
    }

    @Override
    public synchronized List<ScopeSignOff> findSignOffs(String sessionId, String versionId) {
        List<ScopeSignOff> out = new ArrayList<>();
        for (ScopeSignOff signOff : signOffs.values()) {
            if (signOff.sessionId().equals(sessionId)
                    && (versionId == null || versionId.equals(signOff.versionId()))) {
                out.add(signOff);
            }
        }
        return List.copyOf(out);
    }

    @Override
    public synchronized Optional<ScopeSignOff> findSignOffById(String id) {
        return Optional.ofNullable(signOffs.get(id));
    }

    @Override
    public synchronized ScopeSignOff addSignOff(String sessionId, ScopeSignOff signOff) {
        ScopeSignOff existing = signOffs.get(signOff.id());
        if (existing != null) {
            if (!existing.sessionId().equals(sessionId)) {
                throw new OptimisticLockException("Sign-off id belongs to another session.");
            }
            return existing;
        }
        signOffs.put(signOff.id(), signOff);
        return signOff;
    }

    @Override
    public synchronized boolean saveFeedbackAndCompleteInvitation(Invitation invitation, Feedback fb) {
        if (feedback.containsKey(fb.invitationId())) {
            return false;
        }
        saveInvitation(invitation);
        feedback.put(fb.invitationId(), fb);
        return true;
    }

    @Override
    public synchronized boolean hasFeedback(String invitationId) {
        return feedback.containsKey(invitationId);
    }

    @Override
    public synchronized Optional<Feedback> findFeedbackById(String id) {
        return feedback.values().stream().filter(f -> f.id().equals(id)).findFirst();
    }

    @Override
    public synchronized void saveFeedback(Feedback fb) {
        feedback.put(fb.invitationId(), fb);
    }

    @Override
    public synchronized List<Feedback> listFeedback() {
        return List.copyOf(feedback.values());
    }

    @Override
    public String mode() {
        return "memory";
    }

    private void ensureRoundKeyFree(InvitationRound round, String allowedExistingId) {
        for (InvitationRound existing : rounds.values()) {
            if (existing.invitationId().equals(round.invitationId())
                    && existing.roundNumber() == round.roundNumber()
                    && !existing.id().equals(allowedExistingId)) {
                throw new OptimisticLockException("This round already exists.");
            }
        }
    }

    private void evictExpired() {
        Instant cutoff = Instant.now().minus(TTL);
        sessions.values().removeIf(s -> s.updatedAt().isBefore(cutoff));
    }
}
