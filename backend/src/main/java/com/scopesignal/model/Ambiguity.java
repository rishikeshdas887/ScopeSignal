package com.scopesignal.model;

import java.util.List;

public record Ambiguity(
        String id,
        String term,
        String quote,
        String whyUnclear,
        List<String> relatedRequirementIds,
        String source) {
}
