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
        int order) {

    public static ClientQuestion of(ClarificationQuestion q) {
        return new ClientQuestion(q.id(), q.text(), q.priority(), q.answerType(), q.options(),
                q.allowOther(), q.allowNotDecided(), q.order());
    }
}
