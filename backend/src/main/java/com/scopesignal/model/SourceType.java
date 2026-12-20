package com.scopesignal.model;

/** Where a piece of scope information comes from. Kept strictly separate. */
public enum SourceType {
    ORIGINAL_REQUEST,
    CLIENT_RESPONSE,
    FREELANCER_EDIT,
    AI_SUGGESTION
}
