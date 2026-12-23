package com.scopesignal.web.dto;

import java.time.Instant;

import com.scopesignal.model.Invitation;

/** Freelancer view of one invitation. Never includes the token or token hash. */
public record InvitationView(
        String id,
        String status,
        Instant createdAt,
        Instant expiresAt,
        Instant respondedAt,
        boolean feedbackRequested,
        boolean feedbackSubmitted,
        boolean briefPublished) {

    public static InvitationView of(Invitation inv, Instant now) {
        return new InvitationView(
                inv.id(), inv.effectiveStatus(now), inv.createdAt(), inv.expiresAt(), inv.respondedAt(),
                inv.feedbackRequested(), inv.feedbackSubmittedAt() != null, inv.briefPublishedAt() != null);
    }
}
