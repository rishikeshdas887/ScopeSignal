package com.scopesignal.persistence;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Creates the PostgreSQL repository when DATABASE_URL is set. Without it the
 * app uses an in-memory repository and reports "memory" in /api/health.
 * Migrations run once at startup from db/migration.
 */
@Configuration
public class PersistenceConfig {

    private static final Logger log = LoggerFactory.getLogger(PersistenceConfig.class);

    @FunctionalInterface
    interface PoolFactory {
        HikariDataSource create(String rawUrl, String username, String password, int poolSize);
    }

    private final PoolFactory poolFactory;

    public PersistenceConfig() {
        this(PersistenceConfig::buildDataSource);
    }

    PersistenceConfig(PoolFactory poolFactory) {
        this.poolFactory = poolFactory;
    }

    /**
     * Builds the only repository for the application. In PostgreSQL mode this
     * creates one HikariCP pool, verifies it, runs migrations on that same pool,
     * and injects the pool into the repository. Health reads the repository mode,
     * so startup never creates a second pool.
     */
    @Bean
    public SessionRepository sessionRepository(
            @Value("${scopesignal.database.url:}") String url,
            @Value("${scopesignal.database.username:}") String username,
            @Value("${scopesignal.database.password:}") String password,
            @Value("${scopesignal.database.pool-size:3}") int poolSize) {
        if (url == null || url.isBlank()) {
            log.info("Persistence mode: memory (DATABASE_URL is not set; data is not permanent)");
            return new InMemorySessionRepository();
        }
        HikariDataSource dataSource = poolFactory.create(url, username, password, poolSize);
        try {
            verifyConnection(dataSource);
            runMigrations(dataSource);
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
        log.info("Persistence mode: postgres (migrations applied)");
        return new JdbcSessionRepository(dataSource);
    }

    @Bean
    public PersistenceInfo persistenceInfo(SessionRepository sessionRepository) {
        return new PersistenceInfo(sessionRepository.mode());
    }

    static HikariDataSource buildDataSource(String rawUrl, String username, String password, int poolSize) {
        String jdbcUrl = rawUrl.trim();
        String user = username == null ? "" : username.trim();
        String pass = password == null ? "" : password;
        if (jdbcUrl.startsWith("postgres://") || jdbcUrl.startsWith("postgresql://")) {
            try {
                URI uri = URI.create(jdbcUrl);
                if (uri.getUserInfo() != null && user.isEmpty()) {
                    String[] parts = uri.getUserInfo().split(":", 2);
                    user = parts[0];
                    pass = parts.length > 1 ? parts[1] : "";
                }
                String hostPart = uri.getHost()
                        + (uri.getPort() > 0 ? ":" + uri.getPort() : "")
                        + (uri.getPath() == null ? "" : uri.getPath())
                        + (uri.getQuery() == null ? "" : "?" + uri.getQuery());
                jdbcUrl = "jdbc:postgresql://" + hostPart;
            } catch (RuntimeException e) {
                throw new IllegalStateException("DATABASE_URL is not a valid PostgreSQL URL.");
            }
        }
        if (!jdbcUrl.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("DATABASE_URL must start with postgresql:// or jdbc:postgresql://.");
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(user);
        config.setPassword(pass);
        config.setMaximumPoolSize(Math.max(1, Math.min(poolSize, 5)));
        config.setMinimumIdle(1);
        config.setConnectionTimeout(10_000);
        config.setPoolName("scopesignal-db");
        return new HikariDataSource(config);
    }

    private static void verifyConnection(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection()) {
            if (!conn.isValid(5)) {
                throw new IllegalStateException("Database connection check failed.");
            }
            log.info("Database connection is ready.");
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not connect to the configured database. Check DATABASE_URL, DATABASE_USERNAME "
                            + "and DATABASE_PASSWORD.", e);
        }
    }

    private static final long MIGRATION_LOCK_KEY = 0x53434F5045534947L;

    static void runMigrations(DataSource dataSource) {
        try (Connection lockConnection = dataSource.getConnection()) {
            // One connection holds a session-level advisory lock, so two instances that
            // start at the same time cannot apply the same migration twice.
            try (PreparedStatement lock = lockConnection.prepareStatement("SELECT pg_advisory_lock(?)")) {
                lock.setLong(1, MIGRATION_LOCK_KEY);
                lock.execute();
            }
            try {
                // Each migration runs in one transaction. A partial failure rolls back all
                // statements and the version row, so the next startup can retry cleanly.
                TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
                tx.executeWithoutResult(status -> applyMigrations(new JdbcTemplate(dataSource)));
            } finally {
                try (PreparedStatement unlock = lockConnection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                    unlock.setLong(1, MIGRATION_LOCK_KEY);
                    unlock.execute();
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Database migration failed. Check the database user permissions and migration SQL.", e);
        }
    }

    private static final List<String> MIGRATIONS =
            List.of("V1__init.sql", "V2__session_version.sql", "V3__round3_portal_and_signoff.sql");

    private static void applyMigrations(JdbcTemplate jdbc) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS schema_migrations (
                  version VARCHAR(100) PRIMARY KEY,
                  applied_at TIMESTAMPTZ NOT NULL
                )
                """);
        List<String> applied = jdbc.query(
                "SELECT version FROM schema_migrations", (rs, n) -> rs.getString(1));
        for (String version : MIGRATIONS) {
            if (applied.contains(version)) {
                continue;
            }
            String sql;
            try (InputStream in = new ClassPathResource("db/migration/" + version).getInputStream()) {
                sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new IllegalStateException("Could not read database migration " + version, e);
            }
            List<String> statements = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (String line : sql.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                    continue;
                }
                current.append(line).append('\n');
                if (trimmed.endsWith(";")) {
                    String statement = current.toString().trim();
                    statements.add(statement.substring(0, statement.length() - 1));
                    current.setLength(0);
                }
            }
            for (String statement : statements) {
                jdbc.execute(statement);
            }
            jdbc.update("INSERT INTO schema_migrations (version, applied_at) VALUES (?, ?)",
                    version, OffsetDateTime.now(ZoneOffset.UTC));
        }
    }
}
