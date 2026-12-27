package com.scopesignal.web.dto;

import com.scopesignal.model.ResponseAnswerState;

/**
 * Freelancer review of one reconciled answer. action is optional:
 * APPROVE, REJECT, REQUEST_CLARIFICATION or SETTLE. Without an action the legacy
 * save-review behaviour is used. reason is required for reject, clarification and settle.
 */
public record AnswerUpdateRequest(
        ResponseAnswerState state,
        String answerText,
        String interpretation,
        Boolean applyToScope,
        String action,
        String reason) {

    public AnswerUpdateRequest(ResponseAnswerState state, String answerText, String interpretation,
                               Boolean applyToScope) {
        this(state, answerText, interpretation, applyToScope, null, null);
    }
}
