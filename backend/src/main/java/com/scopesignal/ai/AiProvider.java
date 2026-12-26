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

    /** True when this provider can also review client responses. */
    default boolean supportsReconciliation() {
        return false;
    }

    /**
     * Reviews client answers against approved questions. The payload is untrusted
     * data and the returned JSON must match ai/reconciliation-schema.json.
     */
    default String generateReconciliation(String payloadJson) {
        throw new UnsupportedOperationException("Reconciliation is not supported by this AI provider.");
    }
}
