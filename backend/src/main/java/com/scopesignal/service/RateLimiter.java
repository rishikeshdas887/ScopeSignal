package com.scopesignal.service;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * In-memory token bucket limiter. Each key has its own bucket with a capacity
 * equal to the limit and a refill of `limit` tokens per window. One instance
 * lives in one backend process.
 */
public final class RateLimiter {

    private static final long CLEANUP_AFTER_NANOS = Duration.ofMinutes(10).toNanos();
    private static final int CLEANUP_THRESHOLD = 5000;

    private final LongSupplier nanoClock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter() {
        this(System::nanoTime);
    }

    public RateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    public Decision tryAcquire(String key, int limit, Duration window) {
        if (limit <= 0 || window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Limit and window must be positive.");
        }
        long now = nanoClock.getAsLong();
        if (buckets.size() > CLEANUP_THRESHOLD) {
            cleanup(now);
        }
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(limit, now));
        synchronized (bucket) {
            long elapsed = Math.max(0L, now - bucket.lastRefillNanos);
            double refill = (elapsed / (double) window.toNanos()) * limit;
            bucket.tokens = Math.min(limit, bucket.tokens + refill);
            bucket.lastRefillNanos = now;
            if (bucket.tokens >= 1.0) {
                bucket.tokens -= 1.0;
                return new Decision(true, 0);
            }
            double neededNanos = (1.0 - bucket.tokens) * (window.toNanos() / (double) limit);
            long retryAfter = Math.max(1L, (long) Math.ceil(neededNanos / 1_000_000_000.0));
            return new Decision(false, retryAfter);
        }
    }

    private void cleanup(long now) {
        buckets.entrySet().removeIf(e -> now - e.getValue().lastRefillNanos > CLEANUP_AFTER_NANOS);
    }

    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    private static final class Bucket {
        private double tokens;
        private volatile long lastRefillNanos;

        private Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefillNanos = now;
        }
    }
}
