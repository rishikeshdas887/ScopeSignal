package com.scopesignal.web.dto;

import com.scopesignal.model.ResponseAnswerState;

/** Freelancer review of one reconciled answer. */
public record AnswerUpdateRequest(
        ResponseAnswerState state,
        String answerText,
        String interpretation,
        Boolean applyToScope) {
}
