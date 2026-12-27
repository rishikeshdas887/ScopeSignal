package com.scopesignal.model;

import java.util.List;

/**
 * One approved question matched to the text of a client response.
 * answerText is exact text from the client response (empty when unanswered).
 * suggestedState is what the rules or AI found; state is the reviewed state.
 * decisionState is the reviewer decision lifecycle: DRAFT, APPROVED, REJECTED,
 * CLARIFICATION_REQUESTED or SETTLED.
 */
public record ResponseAnswer(
        String id,
        String questionId,
        String questionText,
        String answerText,
        ResponseAnswerState state,
        ResponseAnswerState suggestedState,
        String interpretation,
        String note,
        List<String> relatedRequirementIds,
        String appliedRequirementId,
        String decisionState,
        String decisionReason,
        String decisionAt) {

    public static final String DRAFT = "DRAFT";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CLARIFICATION_REQUESTED = "CLARIFICATION_REQUESTED";
    public static final String SETTLED = "SETTLED";

    /** Kept for older callers and reconstructed sessions without a recorded decision. */
    public ResponseAnswer(String id, String questionId, String questionText, String answerText,
                          ResponseAnswerState state, ResponseAnswerState suggestedState, String interpretation,
                          String note, List<String> relatedRequirementIds, String appliedRequirementId) {
        this(id, questionId, questionText, answerText, state, suggestedState, interpretation, note,
                relatedRequirementIds, appliedRequirementId, DRAFT, null, null);
    }

    public ResponseAnswer {
        relatedRequirementIds = relatedRequirementIds == null ? List.of() : List.copyOf(relatedRequirementIds);
        if (decisionState == null || decisionState.isBlank()) {
            decisionState = DRAFT;
        }
    }

    public ResponseAnswer withDecision(String newDecisionState, String reason, String at) {
        return new ResponseAnswer(id, questionId, questionText, answerText, state, suggestedState, interpretation,
                note, relatedRequirementIds, appliedRequirementId, newDecisionState, reason, at);
    }
}
