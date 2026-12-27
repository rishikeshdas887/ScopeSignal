package com.scopesignal.web.dto;

import java.time.Instant;
import java.util.Map;

public record ClientDraftView(
        String status,
        int roundNumber,
        Map<String, String> answers,
        long version,
        Instant updatedAt) {

    public ClientDraftView {
        answers = answers == null ? Map.of() : Map.copyOf(answers);
    }
}
