package com.scopesignal.model;

/**
 * Proof attached to a requirement. verified is true only when the backend
 * found the quote in the named source.
 */
public record Evidence(
        String quote,
        SourceType sourceType,
        String sourceId,
        boolean verified,
        String verificationNote) {
}
