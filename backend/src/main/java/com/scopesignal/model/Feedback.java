package com.scopesignal.model;

/** Anonymous client feedback. One submission per invitation. No identity fields are collected. */
public record Feedback(
        String id,
        String invitationId,
        String sessionId,
        int clarityRating,
        int usefulnessRating,
        int accuracyRating,
        int overallRating,
        String comment,
        boolean consentPublic,
        boolean moderated,
        String createdAt) {

    public Feedback withModerated(boolean value) {
        return new Feedback(id, invitationId, sessionId, clarityRating, usefulnessRating, accuracyRating,
                overallRating, comment, consentPublic, value, createdAt);
    }
}
