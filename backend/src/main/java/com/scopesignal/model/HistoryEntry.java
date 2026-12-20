package com.scopesignal.model;

/** One entry in the clarification history of the brief. */
public record HistoryEntry(String round, String source, String question, String answer, String state, String note) {
}
