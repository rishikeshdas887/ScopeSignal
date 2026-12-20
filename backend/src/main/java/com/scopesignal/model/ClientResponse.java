package com.scopesignal.model;

import java.util.List;

/** One round of client answers, pasted by the freelancer and reconciled by the backend. */
public record ClientResponse(
        String id,
        int round,
        String receivedAt,
        String rawText,
        String engine,
        List<ResponseAnswer> answers) {
}
