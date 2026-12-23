package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.ScopeVersion;

/** Freelancer clarity analytics and scope ledger for one analysis. */
public record SessionInsights(
        int totalApprovedQuestions,
        int fullyAnswered,
        int partiallyAnswered,
        int ambiguous,
        int conflicting,
        int unanswered,
        int remainingUnresolvedDecisions,
        double resolutionRate,
        String label,
        List<String> remainingDecisions,
        List<ScopeEvent> timeline,
        List<ScopeVersion> versions) {
}
