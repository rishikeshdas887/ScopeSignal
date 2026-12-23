package com.scopesignal.service;

import java.time.Instant;
import java.util.UUID;

import com.scopesignal.model.ScopeEvent;

/** Builds scope ledger events without personal data. */
public final class ScopeEvents {

    private ScopeEvents() {
    }

    public static ScopeEvent of(String type, String sourceCategory, String requirementId, String questionId,
                                String previousValue, String newValue, String description) {
        return new ScopeEvent(
                "evt-" + UUID.randomUUID().toString().substring(0, 12),
                type,
                Instant.now().toString(),
                sourceCategory,
                requirementId,
                questionId,
                truncate(previousValue, 500),
                truncate(newValue, 500),
                truncate(description, 500));
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
