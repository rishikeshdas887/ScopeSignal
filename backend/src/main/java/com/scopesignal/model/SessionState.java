package com.scopesignal.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.scopesignal.security.SessionTokens;

/** Session aggregate. Saved as one snapshot row when a database is configured. */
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
    private final List<ScopeEvent> events;

    /** Session without an access token. Used by tests that build state directly. */
    public SessionState(String id, Instant createdAt, String originalRequest, AnalysisResult analysis) {
        this(id, createdAt, createdAt, originalRequest, analysis, null, null, List.of(), null, List.of());
    }

    public SessionState(String id, Instant createdAt, String originalRequest, AnalysisResult analysis,
                        String accessTokenHash) {
        this(id, createdAt, createdAt, originalRequest, analysis, null, accessTokenHash, List.of(), null, List.of());
    }

    public SessionState(String id, Instant createdAt, Instant updatedAt, String originalRequest,
                        AnalysisResult analysis, ScopeBrief brief, String accessTokenHash,
                        List<ClientResponse> responses, BriefEdits briefEdits) {
        this(id, createdAt, updatedAt, originalRequest, analysis, brief, accessTokenHash, responses, briefEdits,
                List.of());
    }

    public SessionState(String id, Instant createdAt, Instant updatedAt, String originalRequest,
                        AnalysisResult analysis, ScopeBrief brief, String accessTokenHash,
                        List<ClientResponse> responses, BriefEdits briefEdits, List<ScopeEvent> events) {
        this.id = id;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.originalRequest = originalRequest;
        this.analysis = analysis;
        this.brief = brief;
        this.accessTokenHash = accessTokenHash;
        this.responses = responses == null ? List.of() : List.copyOf(responses);
        this.briefEdits = briefEdits;
        this.events = events == null ? List.of() : List.copyOf(events);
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

    public List<ScopeEvent> events() {
        return events;
    }

    /** SHA-256 hash only. The raw token is never stored. */
    public String accessTokenHash() {
        return accessTokenHash;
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
                responses, briefEdits, events);
    }

    /** Returns a copy with a replaced brief; the original request, analysis and responses stay. */
    public SessionState withBrief(ScopeBrief newBrief, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, newBrief, accessTokenHash,
                responses, briefEdits, events);
    }

    /** Returns a copy with a replaced brief and replaced manual edits (null clears the edits). */
    public SessionState withBriefAndEdits(ScopeBrief newBrief, BriefEdits newEdits, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, newBrief, accessTokenHash,
                responses, newEdits, events);
    }

    /** Returns a copy with new responses. The cached brief is cleared so it rebuilds from current data. */
    public SessionState withResponses(List<ClientResponse> newResponses, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, null, accessTokenHash,
                List.copyOf(newResponses), briefEdits, events);
    }

    /** Returns a copy with a new analysis and new responses. The cached brief is cleared. */
    public SessionState withAnalysisAndResponses(
            AnalysisResult newAnalysis, List<ClientResponse> newResponses, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, newAnalysis, null, accessTokenHash,
                List.copyOf(newResponses), briefEdits, events);
    }

    /** Returns a copy with one more ledger event. */
    public SessionState withEvent(ScopeEvent event, Instant now) {
        if (event == null) {
            return this;
        }
        List<ScopeEvent> next = new ArrayList<>(events);
        next.add(event);
        return new SessionState(id, createdAt, now, originalRequest, analysis, brief, accessTokenHash,
                responses, briefEdits, next);
    }

    public SessionState withEvents(List<ScopeEvent> newEvents, Instant now) {
        return new SessionState(id, createdAt, now, originalRequest, analysis, brief, accessTokenHash,
                responses, briefEdits, newEvents == null ? List.of() : newEvents);
    }
}
