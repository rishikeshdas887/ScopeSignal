package com.scopesignal.web.dto;

public record FeedbackSubmitRequest(
        Integer clarity,
        Integer usefulness,
        Integer accuracy,
        Integer overall,
        String comment,
        Boolean consentPublic) {
}
