package com.scopesignal.service;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
    /** Hard cap on tracked keys so a flood of unique client or session keys cannot exhaust memory. */
    static final int MAX_BUCKETS = 20_000;

    private final LongSupplier nanoClock;
    private final int maxBuckets;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter() {
        this(System::nanoTime, MAX_BUCKETS);
    }

    public RateLimiter(LongSupplier nanoClock) {
        this(nanoClock, MAX_BUCKETS);
    }

    RateLimiter(LongSupplier nanoClock, int maxBuckets) {
        this.nanoClock = nanoClock;
        this.maxBuckets = Math.max(1, maxBuckets);
    }

    public Decision tryAcquire(String key, int limit, Duration window) {
        if (limit <= 0 || window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Limit and window must be positive.");
        }
        long now = nanoClock.getAsLong();
        if (buckets.size() > CLEANUP_THRESHOLD) {
            cleanup(now);
        }
        if (buckets.size() >= maxBuckets && !buckets.containsKey(key)) {
            cleanup(now);
            if (buckets.size() >= maxBuckets) {
                evictOldest();
            }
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

    /** Drops the oldest tenth of the buckets when the map is at its size limit. */
    private void evictOldest() {
        int drop = Math.max(1, maxBuckets / 10);
        List<String> oldest = buckets.entrySet().stream()
                .sorted(Comparator.comparingLong(e -> e.getValue().lastRefillNanos))
                .limit(drop)
                .map(Map.Entry::getKey)
                .toList();
        for (String key : oldest) {
            buckets.remove(key);
        }
    }

    /** Number of tracked buckets. Used by tests to check the bound. */
    int trackedKeys() {
        return buckets.size();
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
