package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Priority;

/** Restricted client-facing question. Internal reasons and requirement links are not exposed. */
public record ClientQuestion(
        String id,
        String text,
        Priority priority,
        AnswerType answerType,
        List<String> options,
        boolean allowOther,
        boolean allowNotDecided,
        int order,
        String whyAsked) {

    public ClientQuestion(String id, String text, Priority priority, AnswerType answerType, List<String> options,
                          boolean allowOther, boolean allowNotDecided, int order) {
        this(id, text, priority, answerType, options, allowOther, allowNotDecided, order, null);
    }

    public static ClientQuestion of(ClarificationQuestion q) {
        String why = q.whyAsked();
        if (why == null && q.parentQuestionId() != null) {
            why = "This follow-up asks for the detail that was not settled in an earlier answer.";
        }
        return new ClientQuestion(q.id(), q.text(), q.priority(), q.answerType(), q.options(),
                q.allowOther(), q.allowNotDecided(), q.order(), why);
    }
}
