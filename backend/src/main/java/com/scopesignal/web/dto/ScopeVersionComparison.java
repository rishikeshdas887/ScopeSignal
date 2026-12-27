package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeVersion;

/** Structured comparison and impact summary for two stored scope versions. */
public record ScopeVersionComparison(
        ScopeVersion from,
        ScopeVersion to,
        List<ScopeChange> changes,
        int added,
        int removed,
        int modified,
        ScopeImpact impact,
        boolean fromHashValid,
        boolean toHashValid) {

    /** Kept for callers that only need the change counts. */
    public ScopeVersionComparison(ScopeVersion from, ScopeVersion to, List<ScopeChange> changes,
                                  int added, int removed, int modified) {
        this(from, to, changes, added, removed, modified, null,
                from != null && from.hashValid(), to != null && to.hashValid());
    }
}
