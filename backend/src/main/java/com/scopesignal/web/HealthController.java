package com.scopesignal.web;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Health check. Reports whether the AI provider is configured, never the key itself.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final String aiProvider;
    private final String apiKey;

    public HealthController(
            @Value("${scopesignal.ai.provider:auto}") String aiProvider,
            @Value("${GEMINI_API_KEY:}") String apiKey) {
        this.aiProvider = aiProvider;
        this.apiKey = apiKey;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "UP",
                "service", "scopesignal-backend",
                "aiMode", resolveAiMode());
    }

    String resolveAiMode() {
        if ("mock".equalsIgnoreCase(aiProvider)) {
            return "mock";
        }
        if (apiKey != null && !apiKey.isBlank()) {
            return "gemini";
        }
        return "mock";
    }
}
