package com.scopesignal.model;

/** One confirmed deliverable in the confirmed-only checklist. */
public record ChecklistItem(String id, String label, String requirementId) {
}
