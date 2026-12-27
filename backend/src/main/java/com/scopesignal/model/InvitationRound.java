package com.scopesignal.model;

import java.time.Instant;
import java.util.List;

/** One published round of approved questions for an invitation. */
public record InvitationRound(
        String id,
        String invitationId,
        int roundNumber,
        List<String> questionIds,
        String status,
        Instant createdAt,
        Instant publishedAt,
        Instant submittedAt) {

    public static final String OPEN = "OPEN";
    public static final String ANSWERED = "ANSWERED";
    public static final String CLOSED = "CLOSED";

    public InvitationRound {
        questionIds = questionIds == null ? List.of() : List.copyOf(questionIds);
    }

    public InvitationRound withStatus(String newStatus, Instant when) {
        return new InvitationRound(id, invitationId, roundNumber, questionIds, newStatus, createdAt,
                publishedAt, ANSWERED.equals(newStatus) ? when : submittedAt);
    }
}
