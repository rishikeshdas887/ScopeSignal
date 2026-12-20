package com.scopesignal.model;

/**
 * Result of creating an analysis. The session access token is returned only in
 * this response; later responses never include it.
 */
public record CreatedAnalysis(SessionView session, String accessToken) {
}
