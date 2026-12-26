package com.scopesignal.ai;

import java.util.List;

import com.scopesignal.model.ResponseAnswerState;

/** Validated AI reconciliation candidates. They are suggestions only and need freelancer review. */
public record AiReconciliation(List<AnswerInsight> answers) {

    public AiReconciliation {
        answers = answers == null ? List.of() : List.copyOf(answers);
    }

    public record AnswerInsight(
            String questionId,
            ResponseAnswerState state,
            String evidenceQuote,
            String interpretation,
            String reason,
            String candidateDecision,
            List<String> missingDetails,
            List<String> conflictsWith,
            String followUpQuestion,
            String followUpReason) {
    }
}
