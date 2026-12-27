package com.scopesignal.model;

import java.util.List;

import com.scopesignal.service.ScopeSnapshots;

/**
 * One immutable, numbered approved scope snapshot. Items and changes contain no personal data.
 * snapshotHash is the SHA-256 of the snapshot contents and is verified on comparison.
 * The short constructors are kept for versions reconstructed from older event-only sessions.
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
        List<String> unresolvedDecisions,
        String snapshotHash) {

    public ScopeVersion(String id, String label, String timestamp, List<ScopeVersionItem> items) {
        this(id, label, timestamp, items, 0, null, label, null, List.of(), List.of(), null);
    }

    public ScopeVersion(String id, String label, String timestamp, List<ScopeVersionItem> items, int number,
                        String origin, String reason, String sourceId, List<ScopeChange> changes,
                        List<String> unresolvedDecisions) {
        this(id, label, timestamp, items, number, origin, reason, sourceId, changes, unresolvedDecisions, null);
    }

    public ScopeVersion {
        items = items == null ? List.of() : List.copyOf(items);
        changes = changes == null ? List.of() : List.copyOf(changes);
        unresolvedDecisions = unresolvedDecisions == null ? List.of() : List.copyOf(unresolvedDecisions);
        if (snapshotHash == null || snapshotHash.isBlank()) {
            snapshotHash = ScopeSnapshots.hash(number, timestamp, items, unresolvedDecisions);
        }
    }

    /** True when the stored hash matches the snapshot contents. */
    public boolean hashValid() {
        return snapshotHash != null && snapshotHash.equals(
                ScopeSnapshots.hash(number, timestamp, items, unresolvedDecisions));
    }
}
