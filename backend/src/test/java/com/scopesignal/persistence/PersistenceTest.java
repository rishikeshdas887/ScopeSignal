package com.scopesignal.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.zaxxer.hikari.HikariDataSource;

import com.scopesignal.ai.MockAiProvider;
import com.scopesignal.model.Feedback;
import com.scopesignal.model.Invitation;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.SessionState;
import com.scopesignal.security.SessionTokens;
import com.scopesignal.service.AnalysisServiceTest;
import com.scopesignal.service.SessionStore;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class PersistenceTest {

    @Test
    void sessionSnapshotRoundTripKeepsStateAndLedger() {
        SessionStore store = new SessionStore();
        String id = AnalysisServiceTest.serviceWithStore(new MockAiProvider(), store)
                .analyze(AnalysisServiceTest.SAMPLE).session().sessionId();
        SessionState original = store.get(id).orElseThrow();
        assertThat(original.events()).isNotEmpty();
        assertThat(original.events().get(0).type()).isEqualTo(ScopeEvent.ORIGINAL_SCOPE);
        assertThat(original.accessTokenHash()).isNotBlank();

        JsonMapper mapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        String json = mapper.writeValueAsString(SessionSnapshot.of(original));
        SessionState restored = mapper.readValue(json, SessionSnapshot.class).toSessionState();

        assertThat(restored.id()).isEqualTo(original.id());
        assertThat(restored.originalRequest()).isEqualTo(original.originalRequest());
        assertThat(restored.accessTokenHash()).isEqualTo(original.accessTokenHash());
        assertThat(restored.createdAt()).isEqualTo(original.createdAt());
        assertThat(restored.analysis().requirements()).hasSameSizeAs(original.analysis().requirements());
        assertThat(restored.events()).hasSameSizeAs(original.events());
        assertThat(restored.events().get(0).id()).isEqualTo(original.events().get(0).id());
    }

    @Test
    void inMemoryRepositoryPersistsInvitationAndEnforcesSingleFeedback() {
        InMemorySessionRepository repo = new InMemorySessionRepository();
        String tokenHash = SessionTokens.hashToken("portal-token-value-long-enough");
        Invitation invitation = new Invitation("inv-1", "sess-1", tokenHash, Instant.now(),
                Instant.now().plusSeconds(3600), Invitation.ACTIVE, null, true, null, Instant.now());
        repo.saveInvitation(invitation);
        assertThat(repo.findInvitationByTokenHash(tokenHash)).isPresent();
        assertThat(repo.findInvitationsBySession("sess-1")).hasSize(1);

        Invitation done = invitation.withFeedbackSubmittedAt(Instant.now());
        Feedback feedback = new Feedback("fb-1", "inv-1", "sess-1", 5, 4, 5, 4, null, false, false,
                Instant.now().toString());
        assertThat(repo.saveFeedbackAndCompleteInvitation(done, feedback)).isTrue();
        assertThat(repo.saveFeedbackAndCompleteInvitation(done, feedback)).isFalse();
        assertThat(repo.hasFeedback("inv-1")).isTrue();
        assertThat(repo.listFeedback()).hasSize(1);
        assertThat(repo.mode()).isEqualTo("memory");
    }

    @Test
    void persistenceConfigUsesMemoryRepositoryWithoutDatabaseUrl() {
        PersistenceConfig config = new PersistenceConfig();
        SessionRepository repository = config.sessionRepository("", "", "", 3);
        assertThat(repository).isInstanceOf(InMemorySessionRepository.class);
        assertThat(config.persistenceInfo(repository).mode()).isEqualTo("memory");
    }

    @Test
    void persistenceConfigRejectsInvalidDatabaseUrlWithClearError() {
        PersistenceConfig config = new PersistenceConfig();
        assertThatThrownBy(() -> config.sessionRepository("mysql://localhost/db", "", "", 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATABASE_URL");
    }

    @Test
    void startupCreatesOnePoolInjectsItIntoRepositoryAndHealthReusesItsMode() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.isValid(anyInt())).thenReturn(true);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        Statement plainStatement = mock(Statement.class);
        when(connection.createStatement()).thenReturn(plainStatement);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getInt(1)).thenReturn(0);
        ResultSetMetaData metadata = mock(ResultSetMetaData.class);
        when(metadata.getColumnCount()).thenReturn(1);
        when(resultSet.getMetaData()).thenReturn(metadata);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(plainStatement.executeQuery(anyString())).thenReturn(resultSet);

        HikariDataSource dataSource = mock(HikariDataSource.class);
        when(dataSource.getConnection()).thenReturn(connection);
        AtomicInteger poolsCreated = new AtomicInteger();
        PersistenceConfig config = new PersistenceConfig((url, username, password, poolSize) -> {
            poolsCreated.incrementAndGet();
            return dataSource;
        });

        SessionRepository repository =
                config.sessionRepository("postgresql://user:pass@localhost:5432/db", "", "", 3);

        assertThat(poolsCreated).hasValue(1);
        assertThat(repository).isInstanceOf(JdbcSessionRepository.class);
        assertThat(repository.mode()).isEqualTo("postgres");
        verify(dataSource, never()).close();

        Field jdbcField = JdbcSessionRepository.class.getDeclaredField("jdbc");
        jdbcField.setAccessible(true);
        JdbcTemplate jdbcTemplate = (JdbcTemplate) jdbcField.get(repository);
        assertThat(jdbcTemplate.getDataSource()).isSameAs(dataSource);

        PersistenceInfo info = config.persistenceInfo(repository);
        assertThat(info.persistent()).isTrue();
        assertThat(poolsCreated).hasValue(1);
        verify(dataSource, never()).close();
    }

    @Test
    void failedStartupClosesThePoolSoNoConnectionLeakRemains() throws Exception {
        HikariDataSource dataSource = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        when(connection.isValid(anyInt())).thenReturn(false);
        try {
            when(dataSource.getConnection()).thenReturn(connection);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        PersistenceConfig config = new PersistenceConfig((url, username, password, poolSize) -> dataSource);

        assertThatThrownBy(() ->
                config.sessionRepository("postgresql://user:pass@localhost:5432/db", "", "", 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Could not connect to the configured database");
        verify(dataSource).close();
    }

    @Test
    void feedbackModelHasNoIdentityFields() {
        List<String> components = List.of(Feedback.class.getRecordComponents()).stream()
                .map(c -> c.getName()).toList();
        assertThat(components).doesNotContain("name", "email", "phone", "company");
    }
}
