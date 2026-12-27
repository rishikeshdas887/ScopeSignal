package com.scopesignal.model;

import java.util.List;

/**
 * One clarification question. The four trailing fields support adaptive follow-up lineage
 * and the reviewer lifecycle. Older callers can still use the 13-argument constructor.
 */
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
        int order,
        String parentQuestionId,
        String lifecycleState,
        String whyAsked,
        int roundNumber) {

    public static final String DRAFT = "DRAFT";
    public static final String APPROVED = "APPROVED";
    public static final String SENT = "SENT";
    public static final String ANSWERED = "ANSWERED";
    public static final String SETTLED = "SETTLED";

    public ClarificationQuestion(String id, String text, String reason, Priority priority, String priorityReason,
                                 AnswerType answerType, List<String> options, boolean allowOther,
                                 boolean allowNotDecided, List<String> relatedRequirementIds, boolean approved,
                                 String origin, int order) {
        this(id, text, reason, priority, priorityReason, answerType, options, allowOther, allowNotDecided,
                relatedRequirementIds, approved, origin, order, null, null, null, 0);
    }

    public ClarificationQuestion {
        options = options == null ? List.of() : List.copyOf(options);
        relatedRequirementIds = relatedRequirementIds == null ? List.of() : List.copyOf(relatedRequirementIds);
    }

    /** Returns a copy with an explicit lifecycle state and the round that sent it. */
    public ClarificationQuestion withLifecycle(String state, int round) {
        return new ClarificationQuestion(id, text, reason, priority, priorityReason, answerType, options,
                allowOther, allowNotDecided, relatedRequirementIds, approved, origin, order, parentQuestionId,
                state, whyAsked, round > 0 ? round : roundNumber);
    }

    /** Returns a copy with approval and lifecycle state updated together. */
    public ClarificationQuestion withApproval(boolean nowApproved) {
        String state = lifecycleState;
        if (state == null || DRAFT.equals(state)) {
            state = nowApproved ? APPROVED : DRAFT;
        }
        return new ClarificationQuestion(id, text, reason, priority, priorityReason, answerType, options,
                allowOther, allowNotDecided, relatedRequirementIds, nowApproved, origin, order, parentQuestionId,
                state, whyAsked, roundNumber);
    }

    /** Returns a copy with a client-safe explanation of why a follow-up is asked. */
    public ClarificationQuestion withWhyAsked(String safeExplanation) {
        return new ClarificationQuestion(id, text, reason, priority, priorityReason, answerType, options,
                allowOther, allowNotDecided, relatedRequirementIds, approved, origin, order, parentQuestionId,
                lifecycleState, safeExplanation, roundNumber);
    }

    /** Returns a copy with lineage metadata set. */
    public ClarificationQuestion withParent(String parentId, String safeExplanation) {
        return new ClarificationQuestion(id, text, reason, priority, priorityReason, answerType, options,
                allowOther, allowNotDecided, relatedRequirementIds, approved, origin, order, parentId,
                lifecycleState, safeExplanation, roundNumber);
    }
}
