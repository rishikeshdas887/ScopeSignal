package com.scopesignal.model;

import java.util.List;

/** A reconstructed scope version for comparison. Items contain text only, never personal data. */
public record ScopeVersion(String id, String label, String timestamp, List<ScopeVersionItem> items) {
}
