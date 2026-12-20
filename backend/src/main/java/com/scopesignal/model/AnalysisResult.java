package com.scopesignal.model;

import java.util.List;

public record AnalysisResult(
        String summary,
        List<Requirement> requirements,
        List<Ambiguity> ambiguities,
        List<MissingDecision> missingDecisions,
        List<ClarificationQuestion> questions,
        String model,
        String generatedAt) {
}
