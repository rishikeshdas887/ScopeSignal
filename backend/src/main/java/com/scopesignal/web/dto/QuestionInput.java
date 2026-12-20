package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.AnswerType;
import com.scopesignal.model.Priority;

/** One question as edited by the freelancer. Nulls are validated in the service. */
public record QuestionInput(
        String id,
        String text,
        String reason,
        Priority priority,
        String priorityReason,
        AnswerType answerType,
        List<String> options,
        Boolean allowOther,
        Boolean allowNotDecided,
        List<String> relatedRequirementIds,
        Boolean approved,
        String origin,
        Integer order) {
}
