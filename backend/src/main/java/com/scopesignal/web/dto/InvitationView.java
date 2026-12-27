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
        boolean briefPublished,
        int currentRound,
        int totalRounds,
        boolean openRound,
        boolean draftSaved) {

    public InvitationView(String id, String status, Instant createdAt, Instant expiresAt, Instant respondedAt,
                          boolean feedbackRequested, boolean feedbackSubmitted, boolean briefPublished) {
        this(id, status, createdAt, expiresAt, respondedAt, feedbackRequested, feedbackSubmitted, briefPublished,
                1, 1, false, false);
    }

    public static InvitationView of(Invitation inv, Instant now) {
        return of(inv, now, 1, 1, false, false);
    }

    public static InvitationView of(Invitation inv, Instant now, int currentRound, int totalRounds,
                                    boolean openRound, boolean draftSaved) {
        return new InvitationView(
                inv.id(), inv.effectiveStatus(now), inv.createdAt(), inv.expiresAt(), inv.respondedAt(),
                inv.feedbackRequested(), inv.feedbackSubmittedAt() != null, inv.briefPublishedAt() != null,
                currentRound, totalRounds, openRound, draftSaved);
    }
}
