package com.scopesignal.model;

import java.util.List;

/**
 * Editable scope clarification record built from accepted data only.
 * manualSections lists the editable fields the freelancer changed by hand.
 * The session id is not part of the brief: it is not needed in exports.
 */
public record ScopeBrief(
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
        List<String> toBeConfirmed,
        List<String> manualSections,
        List<ChecklistItem> confirmedChecklist,
        List<HistoryEntry> clarificationHistory,
        String disclaimer,
        String exportedAt) {
}
