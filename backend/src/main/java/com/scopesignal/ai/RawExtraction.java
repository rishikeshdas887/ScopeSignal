package com.scopesignal.ai;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Raw shape of the model JSON. Fields are nullable so the parser can report
 * clear schema errors. Unknown fields are rejected by the strict mapper.
 */
record RawExtraction(
        String summary,
        List<RawRequirement> requirements,
        List<RawAmbiguity> ambiguities,
        List<RawMissingDecision> missingDecisions,
        List<RawQuestion> questions) {

    record RawRequirement(String category, String text, String status, String quote) {
    }

    record RawAmbiguity(String term, String quote, String whyUnclear) {
    }

    record RawMissingDecision(String topic, String description) {
    }

    record RawQuestion(
            String text,
            String reason,
            String priority,
            String priorityReason,
            String answerType,
            List<String> options,
            Boolean allowOther,
            Boolean allowNotDecided,
            @JsonProperty("relatedRequirementIndex") Integer relatedRequirementIndex) {
    }
}
