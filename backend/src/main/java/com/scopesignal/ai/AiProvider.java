package com.scopesignal.ai;

/**
 * One AI call: return raw JSON text that must match the extraction schema.
 * Implementations must never log the request text.
 */
public interface AiProvider {

    /** Model or mode identifier reported in analysis results. */
    String modelId();

    /**
     * @param requestText original client request, treated as untrusted data
     * @return raw JSON string matching ai/extraction-schema.json
     */
    String generateExtraction(String requestText);
}
