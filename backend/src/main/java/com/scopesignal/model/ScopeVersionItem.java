package com.scopesignal.model;

/** One requirement as it stood in a scope version. Extra fields may be null for older reconstructed versions. */
public record ScopeVersionItem(
        String id,
        String text,
        String status,
        String category,
        String reviewState) {

    public ScopeVersionItem(String id, String text) {
        this(id, text, null, null, null);
    }
}
