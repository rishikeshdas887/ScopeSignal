package com.scopesignal.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.scopesignal.model.SessionState;
import com.zaxxer.hikari.HikariDataSource;

class JdbcSessionRepositoryOptimisticLockTest {

    @Test
    void staleSessionSaveIsRejected() {
        try (HikariDataSource dataSource = TestDatabase.create(2)) {
            JdbcSessionRepository repo = new JdbcSessionRepository(dataSource);

            SessionState session = new SessionState(
                    UUID.randomUUID().toString(),
                    Instant.now(),
                    "optimistic-lock-test",
                    null
            );
            repo.saveSession(session);

            SessionState loaded = repo.findSession(session.id()).orElseThrow();
            assertThat(loaded.version()).isEqualTo(1);
            // Another writer saves first and increments the stored version.
            repo.saveSession(loaded.withAnalysis(loaded.analysis(), Instant.now().plusSeconds(1)));
            SessionState stale = loaded.withAnalysis(loaded.analysis(), Instant.now());
            assertThatThrownBy(() -> repo.saveSession(stale))
                    .isInstanceOf(OptimisticLockException.class)
                    .hasMessageContaining("updated by another writer");

            // The newer database row is unchanged.
            assertThat(repo.findSession(session.id()).orElseThrow().version()).isEqualTo(2);
        }
    }

    @Test
    void twoIndependentInstancesCannotOverwriteEachOther() {
        // Two pools simulate two application instances with separate connections.
        try (HikariDataSource firstPool = TestDatabase.create(2);
             HikariDataSource secondPool = TestDatabase.create(2)) {
            JdbcSessionRepository instanceA = new JdbcSessionRepository(firstPool);
            JdbcSessionRepository instanceB = new JdbcSessionRepository(secondPool);

            SessionState original = new SessionState(
                    UUID.randomUUID().toString(), Instant.now(), "original", null);
            instanceA.saveSession(original);

            SessionState loadedA = instanceA.findSession(original.id()).orElseThrow();
            SessionState loadedB = instanceB.findSession(original.id()).orElseThrow();
            assertThat(loadedA.version()).isEqualTo(loadedB.version());

            SessionState fromA = loadedA.withAnalysis(loadedA.analysis(), Instant.now())
                    .withVersion(loadedA.version());
            SessionState fromB = loadedB.withAnalysis(loadedB.analysis(), Instant.now())
                    .withVersion(loadedB.version());

            instanceA.saveSession(fromA);
            assertThatThrownBy(() -> instanceB.saveSession(fromB))
                    .isInstanceOf(OptimisticLockException.class)
                    .hasMessageContaining("updated by another writer");

            SessionState stored = instanceA.findSession(original.id()).orElseThrow();
            assertThat(stored.version()).isEqualTo(2);
            assertThat(stored.updatedAt()).isEqualTo(fromA.updatedAt());
        }
    }

    @Test
    void concurrentWritersHaveExactlyOneWinner() throws Exception {
        try (HikariDataSource firstPool = TestDatabase.create(2);
             HikariDataSource secondPool = TestDatabase.create(2)) {
            JdbcSessionRepository instanceA = new JdbcSessionRepository(firstPool);
            JdbcSessionRepository instanceB = new JdbcSessionRepository(secondPool);

            SessionState original = new SessionState(
                    UUID.randomUUID().toString(), Instant.now(), "concurrent", null);
            instanceA.saveSession(original);

            SessionState loadedA = instanceA.findSession(original.id()).orElseThrow();
            SessionState loadedB = instanceB.findSession(original.id()).orElseThrow();

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger successes = new AtomicInteger();
            AtomicInteger conflicts = new AtomicInteger();
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    JdbcSessionRepository instance = i == 0 ? instanceA : instanceB;
                    SessionState loaded = i == 0 ? loadedA : loadedB;
                    Instant writeTime = Instant.now().plusSeconds(i + 1);
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        try {
                            instance.saveSession(loaded.withAnalysis(loaded.analysis(), writeTime));
                            successes.incrementAndGet();
                        } catch (OptimisticLockException e) {
                            conflicts.incrementAndGet();
                        }
                        return null;
                    }));
                }
                ready.await();
                start.countDown();
                for (Future<?> future : futures) {
                    future.get();
                }
            } finally {
                pool.shutdownNow();
            }

            assertThat(successes.get()).isEqualTo(1);
            assertThat(conflicts.get()).isEqualTo(1);
            assertThat(instanceA.findSession(original.id()).orElseThrow().version()).isEqualTo(2);
        }
    }
}
