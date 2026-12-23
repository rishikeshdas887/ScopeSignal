package com.scopesignal.persistence;

import java.util.List;
import java.util.Optional;

import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.SessionState;

/** Storage boundary for sessions, invitations and feedback. */
public interface SessionRepository {

    Optional<SessionState> findSession(String id);

    void saveSession(SessionState session);

    List<Invitation> findInvitationsBySession(String sessionId);

    Optional<Invitation> findInvitationById(String id);

    Optional<Invitation> findInvitationByTokenHash(String tokenHash);

    void saveInvitation(Invitation invitation);

    /** Saves the updated session and the invitation in one transaction. */
    boolean saveSessionAndInvitation(SessionState session, Invitation invitation);

    /** Inserts one feedback row and updates the invitation in one transaction. False when feedback already exists. */
    boolean saveFeedbackAndCompleteInvitation(Invitation invitation, Feedback feedback);

    boolean hasFeedback(String invitationId);

    Optional<Feedback> findFeedbackById(String id);

    void saveFeedback(Feedback feedback);

    List<Feedback> listFeedback();

    /** "postgres" when a database is configured, otherwise "memory". */
    String mode();
}
