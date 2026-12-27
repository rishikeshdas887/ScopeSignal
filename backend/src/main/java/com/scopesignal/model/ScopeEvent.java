package com.scopesignal.model;

/** One entry in the scope evolution ledger. No personal information is stored here. */
public record ScopeEvent(
        String id,
        String type,
        String timestamp,
        String sourceCategory,
        String requirementId,
        String questionId,
        String previousValue,
        String newValue,
        String description) {

    public static final String ORIGINAL_SCOPE = "ORIGINAL_SCOPE";
    public static final String ORIGINAL_REQUIREMENT = "ORIGINAL_REQUIREMENT";
    public static final String REQUIREMENT_MODIFIED = "REQUIREMENT_MODIFIED";
    public static final String REQUIREMENT_ADDED = "REQUIREMENT_ADDED";
    public static final String REQUIREMENT_REMOVED = "REQUIREMENT_REMOVED";
    public static final String CLIENT_ANSWER = "CLIENT_ANSWER";
    public static final String ANSWER_DECISION = "ANSWER_DECISION";
    public static final String CLIENT_RESPONSE = "CLIENT_RESPONSE";
    public static final String FREELANCER_EDIT = "FREELANCER_EDIT";
    public static final String CLARIFICATION_ACCEPTED = "CLARIFICATION_ACCEPTED";
    public static final String REQUIREMENT_REJECTED = "REQUIREMENT_REJECTED";
    public static final String UNRESOLVED_DECISION = "UNRESOLVED_DECISION";
    public static final String BRIEF_EDITED = "BRIEF_EDITED";
    public static final String CLIENT_FEEDBACK = "CLIENT_FEEDBACK";
}
