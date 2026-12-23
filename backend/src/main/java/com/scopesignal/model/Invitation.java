package com.scopesignal.model;

import java.time.Instant;

/** An invitation for one client to answer the approved questions of one analysis. Only the token hash is stored. */
public record Invitation(
        String id,
        String sessionId,
        String tokenHash,
        Instant createdAt,
        Instant expiresAt,
        String status,
        Instant respondedAt,
        boolean feedbackRequested,
        Instant feedbackSubmittedAt,
        Instant briefPublishedAt) {

    public static final String ACTIVE = "ACTIVE";
    public static final String COMPLETED = "COMPLETED";
    public static final String REVOKED = "REVOKED";

    public String effectiveStatus(Instant now) {
        if (REVOKED.equals(status)) {
            return REVOKED;
        }
        if (COMPLETED.equals(status)) {
            return COMPLETED;
        }
        return expiresAt != null && expiresAt.isBefore(now) ? "EXPIRED" : ACTIVE;
    }

    public Invitation withStatus(String newStatus) {
        return new Invitation(id, sessionId, tokenHash, createdAt, expiresAt, newStatus, respondedAt,
                feedbackRequested, feedbackSubmittedAt, briefPublishedAt);
    }

    public Invitation withRespondedAt(Instant when) {
        return new Invitation(id, sessionId, tokenHash, createdAt, expiresAt, COMPLETED, when,
                feedbackRequested, feedbackSubmittedAt, briefPublishedAt);
    }

    public Invitation withFeedbackRequested(boolean requested, Instant publishedAt) {
        return new Invitation(id, sessionId, tokenHash, createdAt, expiresAt, status, respondedAt,
                requested, feedbackSubmittedAt, briefPublishedAt == null ? publishedAt : briefPublishedAt);
    }

    public Invitation withFeedbackSubmittedAt(Instant when) {
        return new Invitation(id, sessionId, tokenHash, createdAt, expiresAt, status, respondedAt,
                feedbackRequested, when, briefPublishedAt);
    }
}
