package com.scopesignal.model;

/**
 * One explained difference between two scope versions. No personal data is stored.
 * Types: ADDED, REMOVED, MODIFIED, CLASSIFICATION_CHANGED, ACCEPTANCE_CRITERIA_UPDATED,
 * DEADLINE_UPDATED, DELIVERABLE_UPDATED, BRIEF_EDITED, RESOLVED_DECISION, UNRESOLVED_DECISION.
 */
public record ScopeChange(
        String type,
        String requirementId,
        String before,
        String after,
        String explanation,
        String origin,
        String sourceId,
        String affectedDeliverable) {

    public static final String ADDED = "ADDED";
    public static final String REMOVED = "REMOVED";
    public static final String MODIFIED = "MODIFIED";
    public static final String CLASSIFICATION_CHANGED = "CLASSIFICATION_CHANGED";
    public static final String ACCEPTANCE_CRITERIA_UPDATED = "ACCEPTANCE_CRITERIA_UPDATED";
    public static final String DEADLINE_UPDATED = "DEADLINE_UPDATED";
    public static final String DELIVERABLE_UPDATED = "DELIVERABLE_UPDATED";
    public static final String BRIEF_EDITED = "BRIEF_EDITED";
    public static final String RESOLVED_DECISION = "RESOLVED_DECISION";
    public static final String UNRESOLVED_DECISION = "UNRESOLVED_DECISION";
}
