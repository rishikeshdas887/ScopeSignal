package com.scopesignal.web.dto;

import java.util.List;

import com.scopesignal.model.ScopeChange;
import com.scopesignal.model.ScopeVersion;

/** Result of comparing two stored scope versions. */
public record ScopeVersionComparison(
        ScopeVersion from,
        ScopeVersion to,
        List<ScopeChange> changes,
        int added,
        int removed,
        int modified) {
}
