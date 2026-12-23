package com.scopesignal.persistence;

import com.zaxxer.hikari.HikariDataSource;

/**
 * Creates a real PostgreSQL DataSource from environment variables for
 * integration tests. Fails loudly when the database is not configured so a
 * missing database can never look like a passing test.
 */
final class TestDatabase {

    private TestDatabase() {
    }

    static HikariDataSource create(int poolSize) {
        String url = System.getenv("DATABASE_URL");
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(
                    "DATABASE_URL is required for PostgreSQL integration tests. "
                            + "Set DATABASE_URL (postgresql://user:pass@host:port/db) and optional "
                            + "DATABASE_USERNAME / DATABASE_PASSWORD before running the tests.");
        }
        String username = System.getenv("DATABASE_USERNAME");
        String password = System.getenv("DATABASE_PASSWORD");
        HikariDataSource dataSource = PersistenceConfig.buildDataSource(url, username, password, poolSize);
        try {
            PersistenceConfig.runMigrations(dataSource);
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
        return dataSource;
    }
}
