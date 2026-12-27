package com.scopesignal.web.dto;

import java.util.List;

/** Reviewer sign-off for one scope version. This records a scope decision, not legal acceptance. */
public record ScopeSignOffRequest(
        String requestId,
        String previousVersionId,
        String proposedChange,
        String reviewer,
        String decision,
        String reason,
        String sourceEvidence,
        String clientResponseId,
        List<String> affectedRequirements,
        List<String> affectedDeliverables) {
}
