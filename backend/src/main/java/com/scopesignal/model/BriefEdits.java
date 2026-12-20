package com.scopesignal.model;

import java.util.List;
import java.util.Set;

/**
 * Brief fields the freelancer changed by hand. These values are kept when the
 * accepted data changes the brief. Server-controlled fields (checklist, history,
 * disclaimer) are never stored here.
 */
public record BriefEdits(
        Set<String> sections,
        String projectTitle,
        String objective,
        List<String> deliverables,
        List<String> features,
        List<String> constraints,
        List<String> datesAndMilestones,
        List<String> clientResponsibilities,
        List<String> developerResponsibilities,
        List<String> acceptanceCriteria,
        List<String> unresolvedDecisions,
        List<String> toBeConfirmed) {

    public BriefEdits {
        sections = sections == null ? Set.of() : Set.copyOf(sections);
    }
}
