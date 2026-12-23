package com.scopesignal.web.dto;

import java.util.List;
import java.util.Map;

/** Public anonymous satisfaction summary. Contains no session ids, invitation ids or identities. */
public record SatisfactionSummary(
        boolean sufficient,
        int submissionCount,
        int threshold,
        String message,
        String label,
        Double overallAverage,
        Map<String, Double> averages,
        Map<String, Long> distribution,
        List<TrendPoint> trend,
        List<String> comments,
        List<ReviewSummary> reviews) {
}
