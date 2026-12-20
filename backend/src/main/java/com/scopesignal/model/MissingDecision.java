package com.scopesignal.model;

import java.util.List;

public record MissingDecision(
        String id,
        MissingTopic topic,
        String description,
        List<String> relatedRequirementIds) {
}
