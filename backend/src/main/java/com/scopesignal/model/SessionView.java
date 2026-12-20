package com.scopesignal.model;

import java.time.Instant;
import java.util.List;

public record SessionView(
        String sessionId,
        Instant createdAt,
        Instant updatedAt,
        String originalRequest,
        AnalysisResult analysis,
        List<ClientResponse> responses) {
}
