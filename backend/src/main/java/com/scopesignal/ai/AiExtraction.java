package com.scopesignal.ai;

import java.util.List;

import com.scopesignal.model.AnswerType;
import com.scopesignal.model.MissingTopic;
import com.scopesignal.model.Priority;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;

/** Validated candidates returned by the AI. They are not final truth. */
public record AiExtraction(
        String summary,
        List<ExtractedRequirement> requirements,
        List<ExtractedAmbiguity> ambiguities,
        List<ExtractedMissingDecision> missingDecisions,
        List<ExtractedQuestion> questions) {

    public record ExtractedRequirement(
            RequirementCategory category,
            String text,
            RequirementStatus status,
            String quote) {
    }

    public record ExtractedAmbiguity(String term, String quote, String whyUnclear) {
    }

    public record ExtractedMissingDecision(MissingTopic topic, String description) {
    }

    public record ExtractedQuestion(
            String text,
            String reason,
            Priority priority,
            String priorityReason,
            AnswerType answerType,
            List<String> options,
            boolean allowOther,
            boolean allowNotDecided,
            int relatedRequirementIndex) {
    }
}
