package com.scopesignal.web.dto;

import java.time.Instant;
import java.util.List;

public record ClientPortalView(
        String status,
        Instant expiresAt,
        String introduction,
        String projectTitle,
        List<ClientQuestion> questions,
        boolean alreadyResponded,
        ClientBrief brief,
        boolean feedbackRequested,
        boolean feedbackSubmitted,
        String privacyNotice) {
}
