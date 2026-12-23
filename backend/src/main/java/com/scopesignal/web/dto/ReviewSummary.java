package com.scopesignal.web.dto;

/** Public anonymous client review. Contains no ids or identity fields. */
public record ReviewSummary(
        String comment,
        int overallRating,
        String createdAt) {
}
