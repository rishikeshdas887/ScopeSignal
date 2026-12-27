package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private long now;
    private final RateLimiter limiter = new RateLimiter(() -> now);

    @Test
    void allowsUpToTheLimitThenDeniesWithRetryAfter() {
        Duration window = Duration.ofSeconds(60);

        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("analysis:1.2.3.4", 5, window).allowed()).isTrue();
        }
        RateLimiter.Decision denied = limiter.tryAcquire("analysis:1.2.3.4", 5, window);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(12);
    }

    @Test
    void refillsTokensOverTheWindow() {
        Duration window = Duration.ofSeconds(60);
        limiter.tryAcquire("k", 2, window);
        limiter.tryAcquire("k", 2, window);
        RateLimiter.Decision denied = limiter.tryAcquire("k", 2, window);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(30);

        now += Duration.ofSeconds(29).toNanos();
        assertThat(limiter.tryAcquire("k", 2, window).allowed()).isFalse();

        now += Duration.ofSeconds(1).toNanos();
        assertThat(limiter.tryAcquire("k", 2, window).allowed()).isTrue();
        assertThat(limiter.tryAcquire("k", 2, window).allowed()).isFalse();
    }

    @Test
    void keysAreIndependent() {
        Duration window = Duration.ofSeconds(60);
        limiter.tryAcquire("a", 1, window);
        assertThat(limiter.tryAcquire("a", 1, window).allowed()).isFalse();
        assertThat(limiter.tryAcquire("b", 1, window).allowed()).isTrue();
    }

    @Test
    void retryAfterIsAlwaysAtLeastOneSecond() {
        RateLimiter.Decision denied = limiter.tryAcquire("k", 1, Duration.ofMillis(100));
        assertThat(denied.allowed()).isTrue();
        RateLimiter.Decision second = limiter.tryAcquire("k", 1, Duration.ofMillis(100));
        assertThat(second.allowed()).isFalse();
        assertThat(second.retryAfterSeconds()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void trackedKeysAreBoundedUnderAFloodOfUniqueKeys() {
        long[] clock = {0};
        RateLimiter capped = new RateLimiter(() -> clock[0], 100);
        Duration window = Duration.ofSeconds(60);

        for (int i = 0; i < 2000; i++) {
            assertThat(capped.tryAcquire("client:10.0." + (i / 250) + "." + (i % 250), 5, window).allowed())
                    .isTrue();
            assertThat(capped.trackedKeys()).isLessThanOrEqualTo(100);
        }
        // New keys are still tracked and limited after old buckets were evicted.
        assertThat(capped.tryAcquire("client:new-key", 1, window).allowed()).isTrue();
        assertThat(capped.tryAcquire("client:new-key", 1, window).allowed()).isFalse();
    }

    @Test
    void rejectsInvalidLimits() {
        assertThatThrownBy(() -> limiter.tryAcquire("k", 0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limiter.tryAcquire("k", 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
