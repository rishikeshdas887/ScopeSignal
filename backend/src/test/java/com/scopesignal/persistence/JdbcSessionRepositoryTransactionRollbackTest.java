package com.scopesignal.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;

import com.zaxxer.hikari.HikariDataSource;

class JdbcSessionRepositoryTransactionRollbackTest {

    /** Fails after the response (session) write and before invitation completion. */
    static class FailingInvitationRepository extends JdbcSessionRepository {
        private boolean sessionWritten;

        FailingInvitationRepository(DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public void saveSession(SessionState session) {
            super.saveSession(session);
            sessionWritten = true;
        }

        @Override
        public void saveInvitation(Invitation invitation) {
            if (!sessionWritten) {
                throw new IllegalStateException("invitation write happened before response write");
            }
            throw new IllegalStateException("forced invitation failure");
        }
    }

    @Test
    void clientResponseSubmissionRollsBackOnInvitationFailure() throws Exception {
        try (HikariDataSource dataSource = TestDatabase.create(4)) {
            JdbcSessionRepository repo = new JdbcSessionRepository(dataSource);
            String sessionId = UUID.randomUUID().toString();
            SessionState session = new SessionState(sessionId, Instant.now(), "Build a website.", null);
            repo.saveSession(session);

            String tokenHash = UUID.randomUUID().toString();
            Instant expiresAt = Instant.now().plusSeconds(3600);
            Invitation active = new Invitation(
                    UUID.randomUUID().toString(), sessionId, tokenHash,
                    Instant.now(), expiresAt, Invitation.ACTIVE, null, false, null, null);
            repo.saveInvitation(active);

            // Both operations must use the one transaction-managed DataSource.
            Field jdbcField = JdbcSessionRepository.class.getDeclaredField("jdbc");
            jdbcField.setAccessible(true);
            JdbcTemplate jdbcTemplate = (JdbcTemplate) jdbcField.get(repo);
            Field txField = JdbcSessionRepository.class.getDeclaredField("tx");
            txField.setAccessible(true);
            TransactionTemplate transactionTemplate = (TransactionTemplate) txField.get(repo);
            DataSourceTransactionManager txManager =
                    (DataSourceTransactionManager) transactionTemplate.getTransactionManager();
            assertThat(jdbcTemplate.getDataSource()).isSameAs(dataSource);
            assertThat(txManager.getDataSource()).isSameAs(dataSource);

            SessionState loaded = repo.findSession(sessionId).orElseThrow();
            Instant responseTime = Instant.now();
            ClientResponse response = new ClientResponse(
                    "resp-1", 1, responseTime.toString(), "The launch is 15 March 2027.", "test", List.of());
            ScopeEvent event = new ScopeEvent(
                    UUID.randomUUID().toString(), ScopeEvent.CLIENT_RESPONSE, responseTime.toString(),
                    "CLIENT_ANSWER", null, null, null, null,
                    "Client response round 1 received.");
            SessionState updated = loaded
                    .withResponses(List.of(response), responseTime)
                    .withEvent(event, responseTime);
            Invitation completed = active.withRespondedAt(responseTime);

            FailingInvitationRepository failing = new FailingInvitationRepository(dataSource);
            assertThatThrownBy(() -> failing.saveSessionAndInvitation(updated, completed))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("forced invitation failure");

            // Response, event and session version are rolled back.
            SessionState afterFailure = repo.findSession(sessionId).orElseThrow();
            assertThat(afterFailure.responses()).isEmpty();
            assertThat(afterFailure.events()).isEmpty();
            assertThat(afterFailure.version()).isEqualTo(loaded.version());
            assertThat(afterFailure.updatedAt()).isEqualTo(loaded.updatedAt());
            // Invitation status is unchanged.
            Invitation invitationAfterFailure = repo.findInvitationById(active.id()).orElseThrow();
            assertThat(invitationAfterFailure.status()).isEqualTo(Invitation.ACTIVE);
            assertThat(invitationAfterFailure.respondedAt()).isNull();
            assertThat(invitationAfterFailure.effectiveStatus(Instant.now())).isEqualTo(Invitation.ACTIVE);

            // A later successful submission works with the original version.
            repo.saveSessionAndInvitation(updated, completed);
            SessionState afterSuccess = repo.findSession(sessionId).orElseThrow();
            assertThat(afterSuccess.responses()).hasSize(1);
            assertThat(afterSuccess.responses().get(0).rawText()).isEqualTo("The launch is 15 March 2027.");
            assertThat(afterSuccess.events()).hasSize(1);
            assertThat(afterSuccess.version()).isEqualTo(loaded.version() + 1);
            Invitation invitationAfterSuccess = repo.findInvitationById(active.id()).orElseThrow();
            assertThat(invitationAfterSuccess.status()).isEqualTo(Invitation.COMPLETED);
            assertThat(invitationAfterSuccess.respondedAt()).isNotNull();
        }
    }
}
