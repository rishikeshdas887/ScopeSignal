package com.scopesignal.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the AI provider from configuration.
 * auto: Gemini when GEMINI_API_KEY is set, otherwise the local mock provider.
 */
@Configuration
public class AiProviderConfig {

    private static final Logger log = LoggerFactory.getLogger(AiProviderConfig.class);

    @Bean
    public AiProvider aiProvider(
            @Value("${scopesignal.ai.provider:auto}") String provider,
            @Value("${scopesignal.ai.model:gemini-3.5-flash-lite}") String model,
            @Value("${GEMINI_API_KEY:}") String apiKey,
            @Value("${scopesignal.ai.connect-timeout-ms:10000}") int connectTimeoutMs,
            @Value("${scopesignal.ai.read-timeout-ms:30000}") int readTimeoutMs) {

        String mode = provider == null ? "auto" : provider.trim().toLowerCase();
        boolean keyPresent = apiKey != null && !apiKey.isBlank();

        if ("mock".equals(mode)) {
            log.info("AI provider: mock (no external calls)");
            return new MockAiProvider();
        }
        if ("gemini".equals(mode) && !keyPresent) {
            throw new IllegalStateException("AI_PROVIDER=gemini requires GEMINI_API_KEY to be set.");
        }
        if (keyPresent) {
            log.info("AI provider: gemini (model {})", model);
            return new GeminiAiProvider(model, apiKey, connectTimeoutMs, readTimeoutMs);
        }
        log.info("AI provider: mock (GEMINI_API_KEY is not set)");
        return new MockAiProvider();
    }
}
