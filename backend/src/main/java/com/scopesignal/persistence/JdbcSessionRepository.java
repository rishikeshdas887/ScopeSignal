package com.scopesignal.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.model.InvitationDraft;
import com.scopesignal.model.InvitationRound;
import com.scopesignal.model.ScopeSignOff;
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
    public Optional<InvitationDraft> findDraft(String invitationId) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM invitation_drafts WHERE invitation_id = ?",
                        (rs, n) -> mapDraft(rs), uuid)
                .stream().findFirst();
    }

    @Override
    public InvitationDraft saveDraft(InvitationDraft draft, long expectedVersion, InvitationAuditEvent audit) {
        return tx.execute(status -> {
            int changed;
            String answers = mapper.writeValueAsString(draft.answers());
            if (expectedVersion <= 0) {
                changed = jdbc.update("""
                        INSERT INTO invitation_drafts (invitation_id, round_number, answers, version, updated_at)
                        VALUES (?, ?, CAST(? AS jsonb), 1, ?)
                        ON CONFLICT (invitation_id) DO NOTHING
                        """,
                        UUID.fromString(draft.invitationId()), draft.roundNumber(), answers,
                        ts(draft.updatedAt()));
            } else {
                changed = jdbc.update("""
                        UPDATE invitation_drafts SET
                          round_number = ?,
                          answers = CAST(? AS jsonb),
                          version = version + 1,
                          updated_at = ?
                        WHERE invitation_id = ? AND version = ?
                        """,
                        draft.roundNumber(), answers, ts(draft.updatedAt()),
                        UUID.fromString(draft.invitationId()), expectedVersion);
            }
            if (changed == 0) {
                throw new OptimisticLockException("Draft was updated by another writer.");
            }
            insertAudit(audit);
            return findDraft(draft.invitationId()).orElseThrow();
        });
    }

    @Override
    public void deleteDraft(String invitationId) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid != null) {
            jdbc.update("DELETE FROM invitation_drafts WHERE invitation_id = ?", uuid);
        }
    }

    @Override
    public List<InvitationRound> findRounds(String invitationId) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return List.of();
        }
        return jdbc.query("SELECT * FROM invitation_rounds WHERE invitation_id = ? ORDER BY round_number",
                (rs, n) -> mapRound(rs), uuid);
    }

    @Override
    public Optional<InvitationRound> findRound(String invitationId, int roundNumber) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return Optional.empty();
        }
        return jdbc.query(
                        "SELECT * FROM invitation_rounds WHERE invitation_id = ? AND round_number = ?",
                        (rs, n) -> mapRound(rs), uuid, roundNumber)
                .stream().findFirst();
    }

    @Override
    public void saveRound(InvitationRound round) {
        jdbc.update("""
                INSERT INTO invitation_rounds (id, invitation_id, round_number, question_ids, status,
                  created_at, published_at, submitted_at)
                VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                  status = EXCLUDED.status,
                  question_ids = EXCLUDED.question_ids,
                  published_at = EXCLUDED.published_at,
                  submitted_at = EXCLUDED.submitted_at
                """,
                UUID.fromString(round.id()), UUID.fromString(round.invitationId()), round.roundNumber(),
                mapper.writeValueAsString(round.questionIds()), round.status(), ts(round.createdAt()),
                ts(round.publishedAt()), ts(round.submittedAt()));
    }

    @Override
    public void saveInvitationWithRound(Invitation invitation, InvitationRound round, InvitationAuditEvent audit) {
        tx.executeWithoutResult(status -> {
            saveInvitation(invitation);
            saveRound(round);
            insertAudit(audit);
        });
    }

    @Override
    public void publishRound(SessionState session, Invitation invitation, InvitationRound round,
                             InvitationAuditEvent audit) {
        tx.executeWithoutResult(status -> {
            saveSession(session);
            saveInvitation(invitation);
            saveRound(round);
            insertAudit(audit);
        });
    }

    @Override
    public void saveSubmission(SessionState session, Invitation invitation, InvitationRound round,
                               InvitationAuditEvent audit) {
        tx.executeWithoutResult(status -> {
            saveSession(session);
            saveInvitation(invitation);
            int changed = jdbc.update("""
                    INSERT INTO invitation_rounds (id, invitation_id, round_number, question_ids, status,
                      created_at, published_at, submitted_at)
                    VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET
                      status = EXCLUDED.status,
                      submitted_at = EXCLUDED.submitted_at
                    WHERE invitation_rounds.status = 'OPEN'
                    """,
                    UUID.fromString(round.id()), UUID.fromString(round.invitationId()), round.roundNumber(),
                    mapper.writeValueAsString(round.questionIds()), round.status(), ts(round.createdAt()),
                    ts(round.publishedAt()), ts(round.submittedAt()));
            if (changed == 0) {
                throw new OptimisticLockException("This round was already submitted.");
            }
            jdbc.update("DELETE FROM invitation_drafts WHERE invitation_id = ?",
                    UUID.fromString(invitation.id()));
            insertAudit(audit);
        });
    }

    @Override
    public void revokeInvitation(Invitation invitation, InvitationAuditEvent audit) {
        tx.executeWithoutResult(status -> {
            saveInvitation(invitation);
            jdbc.update("DELETE FROM invitation_drafts WHERE invitation_id = ?",
                    UUID.fromString(invitation.id()));
            insertAudit(audit);
        });
    }

    @Override
    public void addAuditEvent(InvitationAuditEvent event) {
        insertAudit(event);
    }

    @Override
    public List<InvitationAuditEvent> findAuditEvents(String invitationId) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return List.of();
        }
        return jdbc.query(
                "SELECT * FROM invitation_audit_events WHERE invitation_id = ? ORDER BY created_at, id",
                (rs, n) -> mapAudit(rs), uuid);
    }

    @Override
    public boolean hasAuditEvent(String invitationId, String type) {
        UUID uuid = uuidOrNull(invitationId);
        if (uuid == null) {
            return false;
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM invitation_audit_events WHERE invitation_id = ? AND event_type = ?",
                Integer.class, uuid, type);
        return count != null && count > 0;
    }

    @Override
    public List<ScopeSignOff> findSignOffs(String sessionId, String versionId) {
        UUID uuid = uuidOrNull(sessionId);
        if (uuid == null) {
            return List.of();
        }
        if (versionId == null) {
            return jdbc.query("SELECT * FROM scope_signoffs WHERE session_id = ? ORDER BY created_at, id",
                    (rs, n) -> mapSignOff(rs), uuid);
        }
        return jdbc.query("""
                SELECT * FROM scope_signoffs WHERE session_id = ? AND version_id = ?
                ORDER BY created_at, id
                """, (rs, n) -> mapSignOff(rs), uuid, versionId);
    }

    @Override
    public Optional<ScopeSignOff> findSignOffById(String id) {
        UUID uuid = uuidOrNull(id);
        if (uuid == null) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM scope_signoffs WHERE id = ?", (rs, n) -> mapSignOff(rs), uuid)
                .stream().findFirst();
    }

    @Override
    public ScopeSignOff addSignOff(String sessionId, ScopeSignOff signOff) {
        return tx.execute(status -> {
            jdbc.update("""
                    INSERT INTO scope_signoffs (id, session_id, version_id, previous_version_id, proposed_change,
                      reviewer, decision, reason, source_evidence, client_response_id, affected_requirements,
                      affected_deliverables, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)
                    ON CONFLICT (id) DO NOTHING
                    """,
                    UUID.fromString(signOff.id()), UUID.fromString(sessionId), signOff.versionId(),
                    signOff.previousVersionId(), signOff.proposedChange(), signOff.reviewer(), signOff.decision(),
                    signOff.reason(), signOff.sourceEvidence(), signOff.clientResponseId(),
                    mapper.writeValueAsString(signOff.affectedRequirements()),
                    mapper.writeValueAsString(signOff.affectedDeliverables()), ts(signOff.createdAt()));
            ScopeSignOff stored = findSignOffById(signOff.id()).orElseThrow();
            if (!stored.sessionId().equals(sessionId)) {
                throw new OptimisticLockException("Sign-off id belongs to another session.");
            }
            return stored;
        });
    }

    private void insertAudit(InvitationAuditEvent event) {
        if (event == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO invitation_audit_events (id, invitation_id, event_type, round_number, actor, detail,
                  created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """,
                UUID.fromString(event.id()), UUID.fromString(event.invitationId()), event.type(),
                event.roundNumber(), event.actor(), event.detail(), ts(event.createdAt()));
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

    private static InvitationDraft mapDraft(ResultSet rs) throws SQLException {
        Map<String, String> answers = new LinkedHashMap<>();
        String json = rs.getString("answers");
        if (json != null && !json.isBlank()) {
            JsonMapper local = JsonMapper.builder().build();
            Map<?, ?> parsed = local.readValue(json, Map.class);
            if (parsed != null) {
                for (Map.Entry<?, ?> entry : parsed.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        answers.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                    }
                }
            }
        }
        return new InvitationDraft(
                rs.getString("invitation_id"),
                rs.getInt("round_number"),
                answers,
                rs.getLong("version"),
                instant(rs, "updated_at"));
    }

    private static InvitationRound mapRound(ResultSet rs) throws SQLException {
        List<String> ids = new ArrayList<>();
        String json = rs.getString("question_ids");
        if (json != null && !json.isBlank()) {
            JsonMapper local = JsonMapper.builder().build();
            List<?> parsed = local.readValue(json, List.class);
            if (parsed != null) {
                for (Object item : parsed) {
                    if (item != null) {
                        ids.add(String.valueOf(item));
                    }
                }
            }
        }
        return new InvitationRound(
                rs.getString("id"),
                rs.getString("invitation_id"),
                rs.getInt("round_number"),
                ids,
                rs.getString("status"),
                instant(rs, "created_at"),
                instant(rs, "published_at"),
                instant(rs, "submitted_at"));
    }

    private static InvitationAuditEvent mapAudit(ResultSet rs) throws SQLException {
        int round = rs.getInt("round_number");
        Integer roundNumber = rs.wasNull() ? null : round;
        return new InvitationAuditEvent(
                rs.getString("id"),
                rs.getString("invitation_id"),
                rs.getString("event_type"),
                roundNumber,
                rs.getString("actor"),
                rs.getString("detail"),
                instant(rs, "created_at"));
    }

    private static ScopeSignOff mapSignOff(ResultSet rs) throws SQLException {
        return new ScopeSignOff(
                rs.getString("id"),
                rs.getString("session_id"),
                rs.getString("version_id"),
                rs.getString("previous_version_id"),
                rs.getString("proposed_change"),
                rs.getString("reviewer"),
                rs.getString("decision"),
                rs.getString("reason"),
                rs.getString("source_evidence"),
                rs.getString("client_response_id"),
                readStrings(rs.getString("affected_requirements")),
                readStrings(rs.getString("affected_deliverables")),
                instant(rs, "created_at"));
    }

    private static List<String> readStrings(String json) {
        List<String> out = new ArrayList<>();
        if (json != null && !json.isBlank()) {
            JsonMapper local = JsonMapper.builder().build();
            List<?> parsed = local.readValue(json, List.class);
            if (parsed != null) {
                for (Object item : parsed) {
                    if (item != null) {
                        out.add(String.valueOf(item));
                    }
                }
            }
        }
        return List.copyOf(out);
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
