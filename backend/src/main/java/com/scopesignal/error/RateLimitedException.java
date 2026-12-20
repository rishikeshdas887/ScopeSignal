package com.scopesignal.error;

import java.util.Map;

import org.springframework.http.HttpStatus;

/** 429 error that carries the wait time for the Retry-After header. */
public class RateLimitedException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitedException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                "Too many requests. Please wait " + waitText(retryAfterSeconds) + " and try again.", Map.of());
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    private static String waitText(long seconds) {
        long s = Math.max(1L, seconds);
        return s == 1 ? "1 second" : s + " seconds";
    }
}
