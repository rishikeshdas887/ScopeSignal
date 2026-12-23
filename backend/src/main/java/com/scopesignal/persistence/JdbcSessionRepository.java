package com.scopesignal.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.SessionState;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** PostgreSQL repository. Uses conservative pooling and database-level uniqueness for feedback. */
public class JdbcSessionRepository implements SessionRepository {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper mapper;

    public JdbcSessionRepository(javax.sql.DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.mapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    @Override
    public Optional<SessionState> findSession(String id) {
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        List<SessionState> rows = jdbc.query(
                "SELECT data, version FROM sessions WHERE id = ? AND updated_at > NOW() - INTERVAL '2 hours'",
                (rs, n) -> mapper.readValue(rs.getString(1), SessionSnapshot.class).toSessionState()
                        .withVersion(rs.getLong(2)), uuid);
        return rows.stream().findFirst();
    }

    /**
     * Inserts a new session or updates an existing one with one atomic statement.
     * The UPDATE is guarded by the expected version and increments it in the same
     * statement, so two writers on separate connections or application instances
     * cannot silently overwrite each other.
     */
    @Override
    public void saveSession(SessionState session) {
        UUID id = UUID.fromString(session.id());
        String hash = session.accessTokenHash() == null ? "" : session.accessTokenHash();
        String data = mapper.writeValueAsString(SessionSnapshot.of(session));
        int changed;
        if (session.version() <= 0) {
            changed = jdbc.update("""
                    INSERT INTO sessions (id, access_token_hash, created_at, updated_at, data, version)
                    VALUES (?, ?, ?, ?, ?, 1)
                    ON CONFLICT (id) DO NOTHING
                    """,
                    id, hash, ts(session.createdAt()), ts(session.updatedAt()), data);
            if (changed == 0) {
                throw new OptimisticLockException(
                        "Session was created or updated by another writer: " + id);
            }
        } else {
            changed = jdbc.update("""
                    UPDATE sessions SET
                      access_token_hash = ?,
                      updated_at = ?,
                      data = ?,
                      version = version + 1
                    WHERE id = ? AND version = ?
                    """,
                    hash, ts(session.updatedAt()), data, id, session.version());
            if (changed == 0) {
                throw new OptimisticLockException(
                        "Session was updated by another writer: " + id);
            }
        }
        jdbc.update("DELETE FROM sessions WHERE updated_at < NOW() - INTERVAL '7 days'");
    }

    @Override
    public List<Invitation> findInvitationsBySession(String sessionId) {
        UUID uuid = uuidOrNull(sessionId);
        if (uuid == null) {
            return List.of();
        }
        return jdbc.query(
                "SELECT * FROM invitations WHERE session_id = ? ORDER BY created_at DESC",
                (rs, n) -> mapInvitation(rs), uuid);
    }

    @Override
    public Optional<Invitation> findInvitationById(String id) {
        UUID uuid = uuidOrNull(id);
        if (uuid == null) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM invitations WHERE id = ?", (rs, n) -> mapInvitation(rs), uuid)
                .stream().findFirst();
    }

    @Override
    public Optional<Invitation> findInvitationByTokenHash(String tokenHash) {
        return jdbc.query("SELECT * FROM invitations WHERE token_hash = ?",
                        (rs, n) -> mapInvitation(rs), tokenHash)
                .stream().findFirst();
    }

    @Override
    public void saveInvitation(Invitation inv) {
        jdbc.update("""
                INSERT INTO invitations (id, session_id, token_hash, created_at, expires_at, status,
                  responded_at, feedback_requested, feedback_submitted_at, brief_published_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                  status = EXCLUDED.status,
                  expires_at = EXCLUDED.expires_at,
                  responded_at = EXCLUDED.responded_at,
                  feedback_requested = EXCLUDED.feedback_requested,
                  feedback_submitted_at = EXCLUDED.feedback_submitted_at,
                  brief_published_at = EXCLUDED.brief_published_at
                """,
                UUID.fromString(inv.id()), UUID.fromString(inv.sessionId()), inv.tokenHash(),
                ts(inv.createdAt()), ts(inv.expiresAt()), inv.status(),
                ts(inv.respondedAt()), inv.feedbackRequested(), ts(inv.feedbackSubmittedAt()),
                ts(inv.briefPublishedAt()));
    }

    @Override
    public boolean saveSessionAndInvitation(SessionState session, Invitation invitation) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            saveSession(session);
            saveInvitation(invitation);
            return true;
        }));
    }

    @Override
    public boolean saveFeedbackAndCompleteInvitation(Invitation invitation, Feedback fb) {
        try {
            return Boolean.TRUE.equals(tx.execute(status -> {
                jdbc.update("""
                        INSERT INTO feedback (id, invitation_id, session_id, clarity_rating, usefulness_rating,
                          accuracy_rating, overall_rating, comment, consent_public, moderated, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        UUID.fromString(fb.id()), UUID.fromString(fb.invitationId()),
                        UUID.fromString(fb.sessionId()), fb.clarityRating(), fb.usefulnessRating(),
                        fb.accuracyRating(), fb.overallRating(), fb.comment(), fb.consentPublic(),
                        fb.moderated(), ts(Instant.parse(fb.createdAt())));
                jdbc.update("UPDATE invitations SET feedback_submitted_at = ? WHERE id = ?",
                        ts(invitation.feedbackSubmittedAt()), UUID.fromString(invitation.id()));
                return true;
            }));
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }

    @Override
    public boolean hasFeedback(String invitationId) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return false;
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM feedback WHERE invitation_id = ?", Integer.class, uuid);
        return count != null && count > 0;
    }

    @Override
    public Optional<Feedback> findFeedbackById(String id) {
        UUID uuid = uuidOrNull(id);
        if (uuid == null) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM feedback WHERE id = ?", (rs, n) -> mapFeedback(rs), uuid)
                .stream().findFirst();
    }

    @Override
    public void saveFeedback(Feedback fb) {
        jdbc.update("UPDATE feedback SET moderated = ? WHERE id = ?",
                fb.moderated(), UUID.fromString(fb.id()));
    }

    @Override
    public List<Feedback> listFeedback() {
        return jdbc.query("SELECT * FROM feedback ORDER BY created_at", (rs, n) -> mapFeedback(rs));
    }

    @Override
    public String mode() {
        return "postgres";
    }

    private static UUID uuidOrNull(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static OffsetDateTime ts(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Invitation mapInvitation(ResultSet rs) throws SQLException {
        return new Invitation(
                rs.getString("id"),
                rs.getString("session_id"),
                rs.getString("token_hash"),
                instant(rs, "created_at"),
                instant(rs, "expires_at"),
                rs.getString("status"),
                instant(rs, "responded_at"),
                rs.getBoolean("feedback_requested"),
                instant(rs, "feedback_submitted_at"),
                instant(rs, "brief_published_at"));
    }

    private static Feedback mapFeedback(ResultSet rs) throws SQLException {
        return new Feedback(
                rs.getString("id"),
                rs.getString("invitation_id"),
                rs.getString("session_id"),
                rs.getInt("clarity_rating"),
                rs.getInt("usefulness_rating"),
                rs.getInt("accuracy_rating"),
                rs.getInt("overall_rating"),
                rs.getString("comment"),
                rs.getBoolean("consent_public"),
                rs.getBoolean("moderated"),
                instant(rs, "created_at").toString());
    }
}
