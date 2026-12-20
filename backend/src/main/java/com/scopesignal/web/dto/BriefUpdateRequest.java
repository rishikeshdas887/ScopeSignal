package com.scopesignal.web.dto;

import java.util.List;

/** Editable brief fields sent by the freelancer. Server-controlled fields are not part of this request. */
public record BriefUpdateRequest(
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
}
