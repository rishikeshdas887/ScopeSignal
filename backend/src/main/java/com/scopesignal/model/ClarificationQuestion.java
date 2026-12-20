package com.scopesignal.model;

import java.util.List;

public record ClarificationQuestion(
        String id,
        String text,
        String reason,
        Priority priority,
        String priorityReason,
        AnswerType answerType,
        List<String> options,
        boolean allowOther,
        boolean allowNotDecided,
        List<String> relatedRequirementIds,
        boolean approved,
        String origin,
        int order) {
}
