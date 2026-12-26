package com.scopesignal.persistence;

import java.time.Instant;
import java.util.List;

import com.scopesignal.model.AnalysisResult;
import com.scopesignal.model.BriefEdits;
import com.scopesignal.model.ClientResponse;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.model.ScopeEvent;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.model.SessionState;

/** Serializable storage shape for one session. Timestamps are ISO strings. */
public record SessionSnapshot(
        String id,
        String accessTokenHash,
        String createdAt,
        String updatedAt,
        String originalRequest,
        AnalysisResult analysis,
        ScopeBrief brief,
        BriefEdits briefEdits,
        List<ClientResponse> responses,
        List<ScopeEvent> events,
        long version,
        List<ScopeVersion> scopeVersions) {

    public static SessionSnapshot of(SessionState s) {
        return new SessionSnapshot(s.id(), s.accessTokenHash(), s.createdAt().toString(), s.updatedAt().toString(),
                s.originalRequest(), s.analysis(), s.brief(), s.briefEdits(), s.responses(), s.events(), s.version(),
                s.scopeVersions());
    }

    public SessionState toSessionState() {
        return new SessionState(id, Instant.parse(createdAt), Instant.parse(updatedAt), originalRequest,
                analysis, brief, accessTokenHash, responses, briefEdits, events, version, scopeVersions);
    }
}
