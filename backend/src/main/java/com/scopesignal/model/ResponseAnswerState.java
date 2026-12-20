package com.scopesignal.model;

/** How well a client's answer settles one clarification question. */
public enum ResponseAnswerState {
    FULLY_ANSWERED,
    PARTIALLY_ANSWERED,
    AMBIGUOUS,
    CONFLICTING,
    UNANSWERED
}
