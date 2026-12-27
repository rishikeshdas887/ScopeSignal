package com.scopesignal.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import com.scopesignal.model.ScopeVersionItem;

/** Deterministic SHA-256 hashing and verification for immutable scope snapshots. */
public final class ScopeSnapshots {

    private ScopeSnapshots() {
    }

    /**
     * Hashes the immutable snapshot contents: version number, creation timestamp, items and
     * open decisions. The input uses length-prefixed fields so values cannot run into each other.
     */
    public static String hash(int number, String timestamp, List<ScopeVersionItem> items,
                              List<String> unresolvedDecisions) {
        StringBuilder canonical = new StringBuilder();
        field(canonical, "number", String.valueOf(number));
        field(canonical, "timestamp", timestamp == null ? "" : timestamp);
        if (items != null) {
            for (ScopeVersionItem item : items) {
                field(canonical, "item.id", item.id());
                field(canonical, "item.text", item.text());
                field(canonical, "item.status", item.status());
                field(canonical, "item.category", item.category());
                field(canonical, "item.reviewState", item.reviewState());
            }
        }
        if (unresolvedDecisions != null) {
            for (String decision : unresolvedDecisions) {
                field(canonical, "open", decision);
            }
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static void field(StringBuilder out, String name, String value) {
        String v = value == null ? "" : value;
        out.append(name).append(':').append(v.length()).append(':').append(v).append('\n');
    }
}
