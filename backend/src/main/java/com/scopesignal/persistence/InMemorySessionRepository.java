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

    private void evictExpired() {
        Instant cutoff = Instant.now().minus(TTL);
        sessions.values().removeIf(s -> s.updatedAt().isBefore(cutoff));
    }
}
