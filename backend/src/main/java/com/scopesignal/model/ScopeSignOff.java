package com.scopesignal.model;

import java.time.Instant;
import java.util.List;

/**
 * One append-only reviewer sign-off for a scope version. This records a project scope
 * decision. It is not a legal acceptance or a signed contract.
 */
public record ScopeSignOff(
        String id,
        String sessionId,
        String versionId,
        String previousVersionId,
        String proposedChange,
        String reviewer,
        String decision,
        String reason,
        String sourceEvidence,
        String clientResponseId,
        List<String> affectedRequirements,
        List<String> affectedDeliverables,
        Instant createdAt) {

    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CHANGES_REQUESTED = "CHANGES_REQUESTED";

    public ScopeSignOff {
        affectedRequirements = affectedRequirements == null ? List.of() : List.copyOf(affectedRequirements);
        affectedDeliverables = affectedDeliverables == null ? List.of() : List.copyOf(affectedDeliverables);
    }
}
