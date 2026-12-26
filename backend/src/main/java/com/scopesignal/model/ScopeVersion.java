package com.scopesignal.model;

import java.util.List;

/**
 * One immutable, numbered approved scope snapshot. Items and changes contain no personal data.
 * The short constructor is kept for versions reconstructed from older event-only sessions.
 */
public record ScopeVersion(
        String id,
        String label,
        String timestamp,
        List<ScopeVersionItem> items,
        int number,
        String origin,
        String reason,
        String sourceId,
        List<ScopeChange> changes,
        List<String> unresolvedDecisions) {

    public ScopeVersion(String id, String label, String timestamp, List<ScopeVersionItem> items) {
        this(id, label, timestamp, items, 0, null, label, null, List.of(), List.of());
    }

    public ScopeVersion {
        items = items == null ? List.of() : List.copyOf(items);
        changes = changes == null ? List.of() : List.copyOf(changes);
        unresolvedDecisions = unresolvedDecisions == null ? List.of() : List.copyOf(unresolvedDecisions);
    }
}
