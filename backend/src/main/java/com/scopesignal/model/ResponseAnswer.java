package com.scopesignal.model;

import java.util.List;

/**
 * One approved question matched to the text of a client response.
 * answerText is exact text from the client response (empty when unanswered).
 * suggestedState is what the rules found; state is the reviewed state.
 * interpretation is a draft wording for the scope brief that the freelancer can edit.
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
        String appliedRequirementId) {
}
