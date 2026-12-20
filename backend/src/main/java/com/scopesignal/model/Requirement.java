package com.scopesignal.model;

import java.util.List;

public record Requirement(
        String id,
        RequirementCategory category,
        String text,
        RequirementStatus status,
        Evidence evidence,
        ReviewState reviewState,
        String reviewNote,
        String duplicateOf,
        List<String> contradicts) {
}
