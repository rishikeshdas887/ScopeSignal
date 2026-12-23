package com.scopesignal.web;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.persistence.PersistenceInfo;

/**
 * Health check. Reports whether the AI provider is configured, never the key itself.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final String aiProvider;
    private final String apiKey;
    private final String persistence;

    public HealthController(String aiProvider, String apiKey) {
        this(aiProvider, apiKey, "memory");
    }

    @Autowired
    public HealthController(
            @Value("${scopesignal.ai.provider:auto}") String aiProvider,
            @Value("${GEMINI_API_KEY:}") String apiKey,
            PersistenceInfo persistenceInfo) {
        this(aiProvider, apiKey, persistenceInfo.mode());
    }

    HealthController(String aiProvider, String apiKey, String persistence) {
        this.aiProvider = aiProvider;
        this.apiKey = apiKey;
        this.persistence = persistence;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "UP",
                "service", "scopesignal-backend",
                "aiMode", resolveAiMode(),
                "persistence", persistence);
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
