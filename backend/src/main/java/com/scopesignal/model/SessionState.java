package com.scopesignal.model;

import java.time.Instant;
import java.util.List;

import com.scopesignal.security.SessionTokens;

/** In-memory session aggregate. Can be serialised to a database row later. */
public final class SessionState {

    private final String id;
    private final String accessTokenHash;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final String originalRequest;
    private final AnalysisResult analysis;
    private final ScopeBrief brief;
    private final BriefEdits briefEdits;
    private final List<ClientResponse> responses;

    /** Session without an access token. Used by tests that build state directly. */
    public SessionState(String id, Instant createdAt, String originalRequest, AnalysisResult analysis) {
        this(id, createdAt, createdAt, originalRequest, analysis, null, null, List.of(), null);
    }

    public SessionState(String id, Instant createdAt, String originalRequest, AnalysisResult analysis,
                        String accessTokenHash) {
        this(id, createdAt, createdAt, originalRequest, analysis, null, accessTokenHash, List.of(), null);
    }

    private SessionState(String id, Instant createdAt, Instant updatedAt, String originalRequest,
                         AnalysisResult analysis, ScopeBrief brief, String accessTokenHash,
                         List<ClientResponse> responses, BriefEdits briefEdits) {
        this.id = id;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.originalRequest = originalRequest;
        this.analysis = analysis;
        this.brief = brief;
        this.accessTokenHash = accessTokenHash;
        this.responses = responses == null ? List.of() : responses;
        this.briefEdits = briefEdits;
    }

    public String id() {
        return id;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public String originalRequest() {
        return originalRequest;
    }

    public AnalysisResult analysis() {
        return analysis;
    }

    public ScopeBrief brief() {
        return brief;
    }

    public List<ClientResponse> responses() {
        return responses;
    }

    public BriefEdits briefEdits() {
        return briefEdits;
    }

    /** True when the token matches the stored hash. The raw token is never stored. */
    public boolean accessTokenMatches(String token) {
        if (accessTokenHash == null || accessTokenHash.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        return SessionTokens.constantTimeEquals(accessTokenHash, SessionTokens.hashToken(token));
    }

    /** Returns a copy with a replaced analysis result. The cached brief is cleared so it rebuilds from current data. */
    public SessionState withAnalysis(AnalysisResult newAnalysis, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, newAnalysis, null, accessTokenHash,
                responses, briefEdits);
    }

    /** Returns a copy with a replaced brief; the original request, analysis and responses stay. */
    public SessionState withBrief(ScopeBrief newBrief, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, newBrief, accessTokenHash,
                responses, briefEdits);
    }

    /** Returns a copy with a replaced brief and replaced manual edits (null clears the edits). */
    public SessionState withBriefAndEdits(ScopeBrief newBrief, BriefEdits newEdits, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, newBrief, accessTokenHash,
                responses, newEdits);
    }

    /** Returns a copy with new responses. The cached brief is cleared so it rebuilds from current data. */
    public SessionState withResponses(List<ClientResponse> newResponses, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, null, accessTokenHash,
                List.copyOf(newResponses), briefEdits);
    }

    /** Returns a copy with a new analysis and new responses. The cached brief is cleared. */
    public SessionState withAnalysisAndResponses(
            AnalysisResult newAnalysis, List<ClientResponse> newResponses, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, newAnalysis, null, accessTokenHash,
                List.copyOf(newResponses), briefEdits);
    }
}
