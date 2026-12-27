package com.scopesignal.model;

import java.time.Instant;

/** Append-only invitation history event. Never contains the raw token or client identity. */
public record InvitationAuditEvent(
        String id,
        String invitationId,
        String type,
        Integer roundNumber,
        String actor,
        String detail,
        Instant createdAt) {

    public static final String INVITATION_CREATED = "INVITATION_CREATED";
    public static final String DRAFT_CREATED = "DRAFT_CREATED";
    public static final String DRAFT_UPDATED = "DRAFT_UPDATED";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String ROUND_PUBLISHED = "ROUND_PUBLISHED";
    public static final String EXPIRED = "EXPIRED";
    public static final String REVOKED = "REVOKED";
    public static final String FEEDBACK_REQUESTED = "FEEDBACK_REQUESTED";
}
