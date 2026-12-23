package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.ScopeBrief;

/** Published brief shown to the client. Internal checklist and history are not included. */
public record ClientBrief(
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
        String disclaimer) {

    public static ClientBrief of(ScopeBrief brief) {
        return new ClientBrief(brief.projectTitle(), brief.objective(), brief.deliverables(), brief.features(),
                brief.constraints(), brief.datesAndMilestones(), brief.clientResponsibilities(),
                brief.developerResponsibilities(), brief.acceptanceCriteria(), brief.unresolvedDecisions(),
                brief.toBeConfirmed(), brief.disclaimer());
    }
}
